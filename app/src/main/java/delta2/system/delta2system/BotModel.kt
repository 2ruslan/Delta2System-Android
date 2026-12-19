package delta2.system.delta2system

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.security.SecureRandom
import java.text.DateFormat
import java.util.Date

class BotModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("alerts", 0)
    private var polling: Job? = null
    private var pollApi: TelegramApi? = null
    internal var remote: RemoteCamera? = null
        private set
    private var nextUpdate = 0L
    private var resumeJob: Job? = null
    private var lastEventAt = -3600000L
    var interval by mutableIntStateOf(prefs.getInt("interval", 1))
        private set
    var paused by mutableStateOf(false)
        private set
    var control by mutableStateOf(false)
        private set
    var pollError by mutableIntStateOf(0)
        private set

    fun changeInterval(value: Int) {
        interval = value.coerceIn(1, 3600)
        prefs.edit().putInt("interval", interval).apply()
    }

    fun pause(until: Long) {
        resumeJob?.cancel()
        prefs.edit().putLong("until", until).apply()
        val left = until - System.currentTimeMillis()
        paused = left > 0
        if (paused) cancelAuto() else startAuto()
        if (paused && until != Long.MAX_VALUE) {
            resumeJob = viewModelScope.launch {
                delay(left)
                pause(0)
            }
        }
    }

    fun attach(camera: RemoteCamera?) {
        remote = camera
        restartPolling()
    }

    private fun haltPolling() {
        polling?.cancel()
        pollApi?.cancel()
        pollApi = null
        pollError = 0
    }

    private fun restartPolling() {
        haltPolling()
        val camera = remote ?: return
        val link = saved ?: return
        if (!control) return
        val client = TelegramApi()
        pollApi = client
        val since = System.currentTimeMillis() / 1000
        polling = viewModelScope.launch {
            var backoff = 1L
            while (isActive) {
                try {
                    val offset = nextUpdate
                    val batch = withContext(Dispatchers.IO) { client.commands(link, offset) }
                    pollError = 0
                    backoff = 1
                    for (i in 0 until batch.length()) {
                        ensureActive()
                        val update = batch.getJSONObject(i)
                        val id = update.getLong("update_id")
                        if (id < nextUpdate) continue
                        nextUpdate = id + 1
                        val msg = update.optJSONObject("message") ?: continue
                        val cmd = BotMenu.authorized(msg, link, since, System.currentTimeMillis() / 1000) ?: continue
                        camera.execute(cmd, link, sender)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ensureActive()
                    pollError = error(e)
                    val retry = (e as? BotFailure)?.retryAfter?.toLong() ?: 0L
                    delay(maxOf(retry, backoff) * 1000L)
                    backoff = minOf(backoff * 2, 60)
                }
            }
        }
    }

    private val vault = BotVault(app)
    private val api = TelegramApi()
    private val sender = PhotoSender(api, SystemClock::elapsedRealtime)
    private var pairing: Job? = null
    private var sending: Job? = null
    private var pending: BotLink? = null
    private var saved: BotLink? = null
    private class Shot(val jpeg: ByteArray, val caption: String)
    private var queue: Channel<Shot>? = null
    @Volatile var autoPermit: PhotoPermit? = null
        private set
    var manualPermit = PhotoPermit()
        private set
    private var cameraReady = false

    fun cameraReady(ready: Boolean) {
        if (cameraReady == ready) return
        cameraReady = ready
        if (ready) startAuto() else {
            cancelAuto()
            manualPermit.revoke()
            manualPermit = PhotoPermit()
        }
    }

    var enabled by mutableStateOf(false)
        private set
    var busy by mutableStateOf(true)
        private set
    var username by mutableStateOf("")
        private set
    var code by mutableStateOf("")
        private set
    var recipient by mutableStateOf<Recipient?>(null)
        private set
    var linked by mutableStateOf(false)
        private set
    var status by mutableIntStateOf(0)
        private set

    init {
        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) { vault.load() }
                if (data != null) activate(data.first, data.second)
            } catch (_: Exception) {
                status = R.string.bot_storage
            } finally { busy = false }
        }
    }

    private fun error(e: Exception): Int = when ((e as? BotFailure)?.code) {
        401, 404 -> R.string.bot_invalid
        403 -> R.string.bot_blocked
        409 -> R.string.bot_conflict
        429 -> R.string.bot_rate
        else -> R.string.bot_network
    }

    fun pair(input: String) {
        if (busy || linked || pairing?.isActive == true) return
        val token = input.trim()
        status = R.string.bot_checking
        pairing = viewModelScope.launch {
            try {
                username = withContext(Dispatchers.IO) { api.identify(token) }
                code = (10000000 + SecureRandom().nextInt(90000000)).toString()
                status = 0
                val expires = SystemClock.elapsedRealtime() + 300_000
                var offset = 0L
                while (isActive) {
                    val batch = withContext(Dispatchers.IO) { api.poll(token, code, offset) }
                    if (SystemClock.elapsedRealtime() >= expires) {
                        cancelPair()
                        status = R.string.bot_timeout
                        return@launch
                    }
                    offset = batch.offset
                    val user = batch.recipient ?: continue
                    pending = BotLink(token, username, user)
                    recipient = user
                    code = ""
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive) return@launch
                username = ""
                code = ""
                status = error(e)
            }
        }
    }

    fun cancelPair() {
        if (linked || busy) return
        pairing?.cancel()
        api.cancel()
        pending = null
        recipient = null
        code = ""
        username = ""
        status = 0
    }

    private fun stopSender() {
        haltPolling()
        enabled = false
        cancelAuto()
        manualPermit.revoke()
        manualPermit = PhotoPermit()
        api.cancel()
    }

    private fun cancelAuto() {
        autoPermit?.revoke()
        autoPermit = null
        queue?.cancel()
        queue = null
        sending?.cancel()
        sending = null
        if (status == R.string.bot_sending || status == R.string.bot_rate) status = 0
    }

    private fun activate(link: BotLink, on: Boolean) {
        saved = link
        linked = true
        username = link.username
        recipient = link.recipient
        pending = null
        status = 0
        enabled = on
        control = link.control
        pause(prefs.getLong("until", 0))
        restartPolling()
    }

    private fun startAuto() {
        val link = saved ?: return
        if (!enabled || paused || !cameraReady || queue != null) return
        val permit = PhotoPermit()
        autoPermit = permit
        // Never retain a backlog of camera frames on a slow connection.
        val shots = Channel<Shot>(Channel.CONFLATED)
        queue = shots
        sending = viewModelScope.launch {
            for (shot in shots) {
                if (!permit.valid) break
                status = R.string.bot_sending
                try {
                    withContext(Dispatchers.IO) {
                        sender.deliver(link, shot.jpeg, shot.caption, permit) {
                            viewModelScope.launch { if (queue === shots) status = R.string.bot_rate }
                        }
                    }
                    status = R.string.bot_sent
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isActive) status = error(e)
                }
            }
        }
    }

    fun configure(on: Boolean, remove: Boolean = false, allowControl: Boolean = control) {
        if (busy) return
        val link = (pending ?: saved)?.let { BotLink(it.token, it.username, it.recipient, allowControl) }
        if (!remove && link == null) return
        busy = true
        stopSender()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (remove) vault.clear() else vault.save(checkNotNull(link), on)
                }
                if (remove) {
                    saved = null
                    control = false
                    nextUpdate = 0L
                    pause(0)
                    linked = false
                    recipient = null
                    username = ""
                    status = 0
                } else activate(checkNotNull(link), on)
            } catch (_: Exception) {
                status = R.string.bot_storage
            } finally { busy = false }
        }
    }

    fun enqueue(bytes: ByteArray?, delta: Int, permit: PhotoPermit?) {
        if (permit == null || permit !== autoPermit) return
        if (bytes == null) {
            status = R.string.bot_capture
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastEventAt < interval * 1000L) return
        lastEventAt = now
        val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date())
        val label = getApplication<Application>().getString(R.string.motion)
        queue?.trySend(Shot(bytes, "$label · Δ $delta\n$time"))
    }

    override fun onCleared() {
        stopSender()
        api.cancel()
    }
}
