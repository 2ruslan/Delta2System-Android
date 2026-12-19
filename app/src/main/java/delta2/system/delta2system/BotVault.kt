package delta2.system.delta2system

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class BotVault(context: Context, private val alias: String = "delta.telegram.v1") {
    private val prefs = context.getSharedPreferences(alias, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    fun save(link: BotLink, enabled: Boolean) {
        val json = JSONObject().put("token", link.token).put("bot", link.username)
            .put("chat", link.recipient.id).put("name", link.recipient.name)
            .put("consentVersion", 1)
            .put("enabled", enabled).put("control", link.control)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(json.toString().toByteArray())
        check(prefs.edit().putString("link", Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
    }

    fun load(): Pair<BotLink, Boolean>? {
        val bytes = Base64.decode(prefs.getString("link", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val json = JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        val consent = json.optInt("consentVersion") == 1
        return Pair(BotLink(json.getString("token"), json.getString("bot"),
            Recipient(json.getLong("chat"), json.getString("name")), consent && json.optBoolean("control", false)),
            consent && json.getBoolean("enabled"))
    }

    fun clear() {
        check(prefs.edit().clear().commit())
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
    }
}
