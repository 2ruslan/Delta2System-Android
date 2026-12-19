package delta2.system.delta2system

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class TelegramTest {
    private val token = "123456:" + "x".repeat(35)
    private fun api(reply: (Request) -> Pair<Int, String>) = TelegramApi(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("api.telegram.org", request.url.host)
            assertTrue(request.url.isHttps)
            val (code, data) = reply(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("test").body(data.toResponseBody()).build()
        }.build()
    )

    @Test fun onlyTheMatchingPrivateUserCanPair() {
        val client = api { request ->
            if (request.url.encodedPath.endsWith("/getMe"))
                200 to """{"ok":true,"result":{"is_bot":true,"username":"DeltaTestBot"}}"""
            else 200 to """{"ok":true,"result":[
                {"update_id":10,"message":{"text":"/start 12345678","chat":{"type":"group","id":1},"from":{"id":1,"is_bot":false}}},
                {"update_id":11,"message":{"text":"/start 12345678","chat":{"type":"private","id":2},"from":{"id":7,"is_bot":false}}},
                {"update_id":12,"message":{"text":"/start 12345678","chat":{"type":"private","id":3},"from":{"id":3,"is_bot":true}}},
                {"update_id":13,"message":{"text":"/start 12345678","chat":{"type":"private","id":5000000001},"from":{"id":5000000001,"is_bot":false,"username":"tester"}}}
            ]}"""
        }
        assertEquals("DeltaTestBot", client.identify(token))
        assertNull(client.poll(token,"00000000",0).recipient)
        val result = client.poll(token,"12345678",0)
        assertEquals(5000000001L, result.recipient!!.id)
        assertEquals("@tester", result.recipient.name)
        assertEquals(14L, result.offset)
    }

    @Test fun invalidTokenNeverMakesARequest() {
        val client = api { error("unexpected request") }
        try { client.identify("bad/token"); fail() }
        catch (e: BotFailure) { assertEquals(401, e.code) }
    }

    @Test fun photoDeliveryHonorsServerAndPerChatLimits() = runBlocking {
        var now = 0L
        val attempts = mutableListOf<Long>()
        val client = api {
            assertTrue(it.url.encodedPath.endsWith("/sendPhoto"))
            val bytes = Buffer().apply { it.body!!.writeTo(this) }.readUtf8()
            assertTrue(bytes.contains("name=\"chat_id\"") && bytes.contains("5000000001"))
            assertTrue(bytes.contains("image/jpeg") && bytes.contains("test-image"))
            assertFalse(bytes.contains(token))
            attempts.add(now)
            if (attempts.size == 1)
                429 to """{"ok":false,"error_code":429,"parameters":{"retry_after":7}}"""
            else 200 to """{"ok":true,"result":{"message_id":42}}"""
        }
        val sender = PhotoSender(client, { now }, { now += it })
        val link = BotLink(token,"Test",Recipient(5000000001L,"Test"))
        repeat(2) { sender.deliver(link,"test-image".toByteArray(),"motion") {} }
        assertEquals(listOf(0L, 7000L, 8000L), attempts)
    }

    @Test fun revokedPhotoCannotRetryOrReachAnotherSession() = runBlocking {
        val first = PhotoPermit()
        val link = BotLink(token, "test", Recipient(5, "test"))
        var calls = 0
        var time = 0L
        val client = api {
            if (++calls == 1) 429 to """{"ok":false,"error_code":429,"parameters":{"retry_after":7}}"""
            else 200 to """{"ok":true,"result":{"message_id":1}}"""
        }
        val sender = PhotoSender(client, { time }, { time += it; first.revoke() })
        sender.deliver(link, byteArrayOf(1), "auto", first) {}
        assertEquals(1, calls)
        sender.deliver(link, byteArrayOf(2), "manual", PhotoPermit()) {}
        sender.deliver(link, byteArrayOf(3), "old", first) {}
        assertEquals(2, calls)
    }

    @Test fun revokedDuringChatIntervalDoesNotSend() = runBlocking {
        var calls = 0
        val link = BotLink(token, "test", Recipient(5, "test"))
        val permit = PhotoPermit()
        val sender = PhotoSender(api {
            calls++
            200 to """{"ok":true,"result":{"message_id":1}}"""
        }, { 0L }, { permit.revoke() })
        repeat(2) { sender.deliver(link, byteArrayOf(1), "motion", permit) {} }
        assertEquals(1, calls)
    }
}
