package delta2.system.delta2system

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

class RemoteCamera(private val context: Context, private val camera: PreviewSession,
                   private val front: () -> Boolean, private val flip: () -> Unit) {
    private val bot get() = camera.bot
    private val uk get() = context.resources.configuration.locales[0].language == "uk"
    private fun tr(a: String, b: String) = if (uk) a else b

    private fun power(): String {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val charge = if (level < 0 || scale <= 0) "?" else "${100 * level / scale}%"
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val network = context.getSystemService(ConnectivityManager::class.java)
        val caps = network.getNetworkCapabilities(network.activeNetwork)
        val connection = when {
            caps == null -> tr("Без мережі", "Offline")
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> tr("Мобільна мережа", "Mobile")
            else -> tr("Мережа", "Online")
        }
        return "🔋 $charge · " + (if (plugged) tr("Зовнішнє живлення", "Plugged in") else tr("Акумулятор", "Battery")) +
            "\n📶 $connection"
    }

    private fun settings(): String =
        tr("Поріг Δ", "Threshold Δ") + ": ${camera.threshold} / $CELLS\n" +
        tr("Чутливість", "Sensitivity") + ": ${camera.sensitivity} / 8\n" +
        tr("Інтервал фото", "Photo interval") + ": ${bot.interval} " + tr("с", "s")

    private fun status(): String {
        val mode = when {
            !bot.enabled -> tr("Сповіщення вимкнено на телефоні", "Alerts disabled on device")
            bot.paused -> tr("Сповіщення на паузі", "Alerts paused")
            else -> tr("Охорона активна", "Armed")
        }
        val lens = when {
            !camera.streaming -> tr("Камеру вимкнено", "Camera off")
            front() -> tr("Фронтальна камера", "Front camera")
            else -> tr("Основна камера", "Rear camera")
        }
        val sample = camera.sample
        return "Δ Delta2System · $mode\n📷 $lens\n" + power() +
            "\nΔ ${sample?.changed ?: 0} / ${camera.threshold} · " +
            tr("Подій", "Events") + ": ${sample?.events ?: 0}"
    }

    suspend fun execute(command: String, link: BotLink, sender: PhotoSender) {
        val part = command.substringBefore(' ')
        val arg = command.substringAfter(' ', "").toIntOrNull()
        val setup = part in listOf("/detector", "/less", "/more", "/lower", "/higher",
            "/shorter", "/longer", "/delta", "/interval", "/sensitivity")
        val off = tr("Спершу увімкніть камеру на телефоні.", "Start the camera on the device first.")
        val text = when (part) {
            "/photo" -> {
                val permit = bot.manualPermit
                val bytes = if (camera.streaming) camera.snapshot() else null
                if (bytes != null) {
                    val caption = "📷 " + DateFormat.getDateTimeInstance().format(Date())
                    withContext(Dispatchers.IO) { sender.deliver(link, bytes, caption, permit) {} }
                    return
                }
                if (camera.streaming) context.getString(R.string.bot_capture) else off
            }
            "/arm", "/disarm", "/mute" -> {
                bot.pause(when (part) {
                    "/mute" -> System.currentTimeMillis() + 300_000
                    "/disarm" -> Long.MAX_VALUE
                    else -> 0L
                })
                if (part == "/mute") tr("🔕 Пауза на 5 хв", "🔕 Paused for 5 min") else status()
            }
            "/camera" -> when {
                !camera.streaming -> off
                !camera.canSwitch -> tr("Немає іншої камери", "No other camera")
                else -> {
                    flip()
                    tr("Перемикаю камеру", "Switching camera")
                }
            }
            "/flash" -> when {
                !camera.streaming -> off
                !camera.hasFlash -> context.getString(R.string.torch_error)
                else -> {
                    val target = !camera.torch
                    camera.toggleTorch()
                    withTimeoutOrNull(2500) { while (target != camera.torch) delay(60) }
                    if (camera.torch != target) context.getString(R.string.torch_error)
                    else if (target) tr("Ліхтар увімкнено", "Torch on") else tr("Ліхтар вимкнено", "Torch off")
                }
            }
            "/power" -> power()
            "/help" -> tr("Кнопки та команди\nПауза вимикає автофото. Фото за запитом доступне, доки камера відкрита.",
                "Controls\nPause stops automatic photos. Manual photos remain available while the camera is open.") +
                "\n/photo /info /arm /disarm /mute\n/flash /camera /power\n/delta 1–784\n/sensitivity 1–8\n/interval 1–3600\n/menu"
            "/info", "/menu" -> status()
            else -> {
                when (part) {
                    "/less" -> camera.changeThreshold(camera.threshold - 1)
                    "/more" -> camera.changeThreshold(camera.threshold + 1)
                    "/lower" -> camera.setSensitivityLevel(camera.sensitivity - 1)
                    "/higher" -> camera.setSensitivityLevel(camera.sensitivity + 1)
                    "/shorter" -> bot.changeInterval(bot.interval - 1)
                    "/longer" -> bot.changeInterval(bot.interval + 1)
                    "/delta" -> if (arg != null && arg in 1..CELLS) camera.changeThreshold(arg)
                    "/sensitivity" -> if (arg != null && arg in 1..8) camera.setSensitivityLevel(arg)
                    "/interval" -> if (arg != null && arg in 1..3600) bot.changeInterval(arg)
                }
                settings() + "\n/delta 1–784 · /sensitivity 1–8 · /interval 1–3600"
            }
        }
        val keyboard = BotMenu.keyboard(uk, setup)
        withContext(Dispatchers.IO) { sender.reply(link, text, keyboard) }
    }
}
