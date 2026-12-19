package delta2.system.delta2system

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BotMenuTest {
    private val link = BotLink("123456:" + "z".repeat(35), "my_bot", Recipient(5000000001L, "Tester"), true)

    @Test fun rejectsStaleForwardedGroupAndForeignMessages() {
        fun message() = JSONObject("""{"date":101,"from":{"id":5000000001,"is_bot":false},
             "chat":{"id":5000000001,"type":"private"},"text":"📷 Фото"}""")
        fun parse(m: JSONObject) = BotMenu.authorized(m, link, 100, 105)
        assertEquals("/photo", parse(message()))
        assertNull(parse(message().put("date", 99)))
        assertNull(parse(message().put("forward_origin", JSONObject())))
        assertNull(parse(message().put("via_bot", JSONObject())))
        assertNull(parse(message().apply { getJSONObject("from").put("id", 1) }))
        assertNull(parse(message().apply { getJSONObject("chat").put("id", 1) }))
        assertNull(parse(message().apply { getJSONObject("chat").put("type", "group") }))
        assertNull(parse(message().apply { getJSONObject("from").put("is_bot", true) }))
        assertNull(parse(message().put("text", "/photo@other_bot")))
        assertNull(parse(message().put("text", "/start 12345678")))
        assertNull(BotMenu.authorized(message(), link, 100, 200))
    }

    @Test fun allKeysWorkInBothLanguages() {
        for (uk in listOf(true, false)) {
            val commands = mutableSetOf<String>()
            for (settings in listOf(true, false)) {
                val keyboard = JSONObject(BotMenu.keyboard(uk, settings))
                assertTrue(keyboard.getBoolean("is_persistent"))
                val rows = keyboard.getJSONArray("keyboard")
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONArray(i)
                    for (j in 0 until row.length())
                        commands += requireNotNull(BotMenu.parse(row.getJSONObject(j).getString("text"), "my_bot"))
                }
            }
            assertEquals(Key.entries.map { it.command }.toSet(), commands)
        }
        assertEquals("/menu", BotMenu.parse("/start","my_bot"))
        assertEquals("/delta 23", BotMenu.parse("/delta@My_Bot 23","my_bot"))
    }

    @Test fun pollingAndSendingAreScopedAndRateLimited() = runBlocking {
        var now = 0L
        val calls = mutableListOf<String>()
        val client = TelegramApi(OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            calls.add(req.url.pathSegments.last())
            val result = when (calls.last()) {
                "getUpdates" -> {
                    val form = req.body as FormBody
                    assertEquals("456",form.value(1))
                    "[]"
                }
                "sendMessage" -> {
                    val form = req.body as FormBody
                    assertEquals("5000000001", form.value(0))
                    assertTrue(JSONObject(form.value(2)).has("keyboard"))
                    """{"message_id":1}"""
                }
                "sendPhoto" -> """{"message_id":2}"""
                else -> error("Unexpected endpoint")
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200)
                .message("ok").body("""{"ok":true,"result":$result}""".toResponseBody()).build()
        }.build())
        client.commands(link,456)
        val sender = PhotoSender(client, { now }, { now += it })
        sender.reply(link,"status",BotMenu.keyboard(true,false))
        sender.deliver(link,byteArrayOf(1),"photo") {}
        assertEquals(1000L, now)
        assertEquals(listOf("getUpdates","sendMessage","sendPhoto"), calls)
    }

    @Test fun higherSensitivityDetectsSmallerBrightnessChanges() {
        fun changed(level: Int): Int {
            val detector = deltamotion.DeltaMotion(28,28)
            detector.setSensitivity(level)
            detector.update(ByteArray(CELLS),28,0,null)
            return detector.update(ByteArray(CELLS){ 10 },28,400,null)
        }
        assertEquals(0,changed(4))
        assertEquals(CELLS,changed(8))
    }
}
