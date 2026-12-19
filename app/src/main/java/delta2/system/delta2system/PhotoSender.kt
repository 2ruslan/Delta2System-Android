package delta2.system.delta2system

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// One sender per private chat. Count from the start of each HTTP request.
class PhotoSender(private val api: TelegramApi, private val now: () -> Long,
                  private val wait: suspend (Long) -> Unit = { delay(it) }) {
    private val lock = Mutex()
    private var next = 0L

    suspend fun deliver(link: BotLink, jpeg: ByteArray, caption: String, permit: PhotoPermit = PhotoPermit(), waiting: () -> Unit) {
        transmit(waiting, permit) { api.send(link, jpeg, caption, permit) }
    }

    suspend fun reply(link: BotLink, text: String, keyboard: String) {
        transmit({}) { api.reply(link, text, keyboard) }
    }

    private suspend fun transmit(waiting: () -> Unit, permit: PhotoPermit? = null, send: () -> Unit) = lock.withLock {
        for (attempt in 0..1) {
            val remaining = next - now()
            if (remaining > 0) wait(remaining)
            currentCoroutineContext().ensureActive()
            if (permit?.valid == false) return@withLock
            next = now() + 1000L
            try {
                send()
                return@withLock
            } catch (e: BotFailure) {
                if (e.code != 429) throw e
                next = now() + maxOf(1, e.retryAfter) * 1000L
                if (attempt == 1) throw e
                waiting()
            }
        }
    }
}
