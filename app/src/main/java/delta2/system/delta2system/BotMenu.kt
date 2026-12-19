package delta2.system.delta2system

import org.json.JSONArray
import org.json.JSONObject

enum class Key(val command: String, val uk: String, val en: String) {
    PHOTO("/photo", "📷 Фото", "📷 Photo"),
    INFO("/info", "📊 Стан", "📊 Status"),
    ARM("/arm", "🟢 Охорона", "🟢 Arm"),
    DISARM("/disarm", "⏸ Пауза", "⏸ Pause"),
    FLASH("/flash", "💡 Ліхтар", "💡 Torch"),
    CAMERA("/camera", "🔄 Камера", "🔄 Camera"),
    DETECTOR("/detector", "⚙️ Детектор", "⚙️ Detector"),
    POWER("/power", "🔋 Живлення", "🔋 Power"),
    MUTE("/mute", "🔕 Пауза 5 хв", "🔕 Pause 5 min"),
    HELP("/help", "❓ Допомога", "❓ Help"),
    LESS("/less", "Δ −1", "Δ −1"), MORE("/more", "Δ +1", "Δ +1"),
    LOWER("/lower", "Чутливість −", "Sensitivity −"),
    HIGHER("/higher", "Чутливість +", "Sensitivity +"),
    SHORTER("/shorter", "Інтервал −1 с", "Interval −1 s"),
    LONGER("/longer", "Інтервал +1 с", "Interval +1 s"),
    MENU("/menu", "↩️ Меню", "↩️ Menu")
}

object BotMenu {
    private val home = listOf(Key.PHOTO, Key.INFO, Key.ARM, Key.DISARM, Key.FLASH, Key.CAMERA,
        Key.DETECTOR, Key.POWER, Key.MUTE, Key.HELP)
    private val detector = listOf(Key.LESS, Key.MORE, Key.LOWER, Key.HIGHER,
        Key.SHORTER, Key.LONGER, Key.MENU, Key.INFO)

    fun keyboard(uk: Boolean, settings: Boolean): String {
        val rows = JSONArray()
        for (row in (if (settings) detector else home).chunked(2)) {
            val buttons = JSONArray()
            row.forEach { buttons.put(JSONObject().put("text", if (uk) it.uk else it.en)) }
            rows.put(buttons)
        }
        return JSONObject().put("keyboard", rows).put("resize_keyboard", true)
            .put("is_persistent", true).toString()
    }

    fun parse(text: String, bot: String): String? {
        val value = text.trim()
        Key.entries.firstOrNull { it.uk == value || it.en == value }?.let { return it.command }
        if (!value.startsWith('/')) return null
        val target = value.substringBefore(' ')
        if ('@' in target && !target.substringAfter('@').equals(bot, true)) return null
        val command = target.substringBefore('@').lowercase()
        val args = value.substringAfter(' ', "").trim()
        if (command == "/start") return if (args.isEmpty()) "/menu" else null
        if (command in listOf("/delta", "/interval", "/sensitivity")) return "$command $args"
        if (args.isNotEmpty()) return null
        return Key.entries.firstOrNull { it.command == command }?.command
    }

    fun authorized(msg: JSONObject, link: BotLink, since: Long, now: Long): String? {
        val chat = msg.optJSONObject("chat") ?: return null
        val from = msg.optJSONObject("from") ?: return null
        val id = link.recipient.id
        if (id <= 0 || chat.optString("type") != "private" || chat.optLong("id") != id ||
            from.optLong("id") != id || from.optBoolean("is_bot", true) ||
            msg.has("forward_origin") || msg.has("via_bot") || msg.has("sender_chat")) return null
        val date = msg.optLong("date")
        if (date < since || date < now - 60 || date > now + 15) return null
        return parse(msg.optString("text"), link.username)
    }
}
