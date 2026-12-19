package delta2.system.delta2system

import android.app.NotificationManager
import android.content.Intent
import android.os.PowerManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BackgroundCameraTest {
    @Test fun screenOffKeepsFramesAndRemotePhotoUntilNotificationStop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        require(context.packageName.endsWith(".qa"))
        val power = context.getSystemService(PowerManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun shell(command: String) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand(command)
            ).use { it.readBytes() }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }
            try {
                runBlocking(Dispatchers.Main) {
                    withTimeout(20000) { while (activity.monitor?.session?.streaming != true) delay(100) }
                    val service = checkNotNull(activity.monitor)
                    val session = service.session
                    val remote = checkNotNull(service.bot.remote)
                    activity.startForegroundService(Intent(activity, CameraService::class.java)
                        .setAction(CameraService.START))
                    withTimeout(10000) { while (!service.background) delay(100) }
                    withContext(Dispatchers.IO) { shell("input keyevent 223") }
                    withTimeout(10000) { while (power.isInteractive) delay(100) }
                    delay(3000)
                    val before = checkNotNull(session.sample)
                    delay(3000)
                    assertFalse(power.isInteractive)
                    assertTrue(service.background)
                    assertSame(remote, service.bot.remote)
                    assertNotSame(before, checkNotNull(session.sample))
                    assertTrue(checkNotNull(session.snapshot()).size > 500)
                    val notification = notifications.activeNotifications.single { it.id == 42 }
                    notification.notification.actions.single().actionIntent.send()
                    withTimeout(8000) { while (service.background || service.running) delay(100) }
                    assertFalse(session.streaming)
                    assertNull(service.bot.remote)
                    assertNull(session.sample)
                }
            } finally {
                shell("input keyevent 224")
                shell("wm dismiss-keyguard")
            }
        }
    }
}
