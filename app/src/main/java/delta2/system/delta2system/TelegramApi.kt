package delta2.system.delta2system

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

// One permit per camera session and delivery mode. Never reuse a revoked permit.
class PhotoPermit {
    @Volatile var valid = true
        private set
    private var active: okhttp3.Call? = null

    @Synchronized fun begin(call: okhttp3.Call) {
        if (!valid) throw IOException("Photo cancelled")
        active = call
    }

    @Synchronized fun finish(call: okhttp3.Call) {
        if (active === call) active = null
    }

    @Synchronized fun revoke() {
        valid = false
        active?.cancel()
        active = null
    }
}

class BotFailure(val code: Int, val retryAfter: Int = 0) : IOException()
class Recipient(val id: Long, val name: String)
class BotLink(val token: String, val username: String, val recipient: Recipient, val control: Boolean = false)
class PairResult(val recipient: Recipient?, val offset: Long)

class TelegramApi(private val http: OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
    .callTimeout(25, TimeUnit.SECONDS).readTimeout(18, TimeUnit.SECONDS).build()) {

    private fun post(token: String, method: String, body: RequestBody, permit: PhotoPermit? = null): JSONObject {
        if (!Regex("[0-9]{5,20}:[A-Za-z0-9_-]{20,120}").matches(token)) throw BotFailure(401)
        val request = Request.Builder().url("https://api.telegram.org/bot$token/$method").post(body).build()
        val call = http.newCall(request)
        permit?.begin(call)
        return try {
            call.execute().use { response ->
                val data = runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrNull()
                if (!response.isSuccessful || data?.optBoolean("ok") != true)
                    throw BotFailure(data?.optInt("error_code", response.code) ?: response.code,
                        data?.optJSONObject("parameters")?.optInt("retry_after") ?: 0)
                data
            }
        } finally {
            permit?.finish(call)
        }
    }

    fun identify(token: String): String {
        val user = post(token, "getMe", FormBody.Builder().build()).getJSONObject("result")
        if (!user.optBoolean("is_bot")) throw BotFailure(401)
        return user.getString("username")
    }

    fun poll(token: String, code: String, offset: Long): PairResult {
        val body = FormBody.Builder().add("timeout", "10").add("offset", offset.toString())
            .add("allowed_updates", "[\"message\"]").build()
        val updates = post(token, "getUpdates", body).getJSONArray("result")
        var next = offset
        for (i in 0 until updates.length()) {
            val update = updates.getJSONObject(i)
            next = maxOf(next, update.getLong("update_id") + 1)
            val msg = update.optJSONObject("message") ?: continue
            if (msg.optString("text").trim() != "/start $code" || msg.has("forward_origin")) continue
            val chat = msg.optJSONObject("chat") ?: continue
            val sender = msg.optJSONObject("from") ?: continue
            val id = chat.optLong("id")
            if (chat.optString("type") != "private" || id <= 0 || sender.optLong("id") != id ||
                sender.optBoolean("is_bot", true)) continue
            val name = sender.optString("username").let { if (it.isEmpty()) sender.optString("first_name") else "@$it" }
            return PairResult(Recipient(id, name), next)
        }
        return PairResult(null, next)
    }

    fun send(link: BotLink, jpeg: ByteArray, caption: String, permit: PhotoPermit) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", link.recipient.id.toString())
            .addFormDataPart("caption", caption)
            .addFormDataPart("photo", "motion.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
            .build()
        post(link.token, "sendPhoto", body, permit).getJSONObject("result").getLong("message_id")
    }

    fun commands(link: BotLink, offset: Long): org.json.JSONArray {
        val body = FormBody.Builder().add("timeout", "10").add("offset", offset.toString())
            .add("allowed_updates", "[\"message\"]").build()
        return post(link.token, "getUpdates", body).getJSONArray("result")
    }

    fun reply(link: BotLink, text: String, keyboard: String) {
        val body = FormBody.Builder().add("chat_id", link.recipient.id.toString())
            .add("text", text).add("reply_markup", keyboard).build()
        post(link.token, "sendMessage", body).getJSONObject("result").getLong("message_id")
    }

    fun cancel() = http.dispatcher.cancelAll()
}
