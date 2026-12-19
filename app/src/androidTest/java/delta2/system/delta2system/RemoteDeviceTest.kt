package delta2.system.delta2system

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class RemoteDeviceTest {
    @Test fun buttonsControlVirtualCameraWithoutTelegramTraffic() {
        require(InstrumentationRegistry.getInstrumentation().targetContext.packageName.endsWith(".qa"))
        val calls = mutableListOf<String>()
        val api = TelegramApi(OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            calls.add(req.url.pathSegments.last())
            if (calls.last() == "sendPhoto") {
                val body = req.body as MultipartBody
                assertTrue(body.parts.last().body.contentLength() > 500)
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200)
                .message("ok").body("""{"ok":true,"result":{"message_id":1}}""".toResponseBody()).build()
        }.build())
        val sender = PhotoSender(api, { 0L }, {})
        val link = BotLink("123456:" + "x".repeat(32), "test", Recipient(5, "test"), true)
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            lateinit var activity: MainActivity
            screen.onActivity { activity = it }
            runBlocking(Dispatchers.Main) {
                withTimeout(15000) { while (activity.monitor?.bot?.remote == null) delay(100) }
                val bot = checkNotNull(activity.monitor).bot
                val remote = checkNotNull(bot.remote)
                suspend fun press(cmd: String) = remote.execute(cmd, link, sender)
                delay(4000)
                press("/menu")
                press("/disarm")
                assertTrue(bot.paused)
                press("/photo")
                assertEquals("sendPhoto", calls.last())
                press("/arm")
                assertFalse(bot.paused)
                press("/interval 23")
                assertEquals(23, bot.interval)
                press("/interval 0")
                assertEquals(23, bot.interval)
                press("/delta 37")
                press("/sensitivity 6")
                press("/power")
                press("/flash")
                press("/camera")
                delay(3500)
                press("/photo")
                assertEquals(2, calls.count { it == "sendPhoto" })
            }
        }
    }
}
