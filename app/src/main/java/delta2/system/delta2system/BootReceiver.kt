package delta2.system.delta2system

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build

enum class BootAction { NONE, START, PROMPT }

fun bootAction(sdk: Int, enabled: Boolean, camera: Boolean, notifications: Boolean): BootAction =
    when {
        !enabled || !camera || !notifications -> BootAction.NONE
        sdk < 30 -> BootAction.START
        else -> BootAction.PROMPT
    }

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !enabled(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val action = bootAction(Build.VERSION.SDK_INT, true,
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
            notificationsReady(context))
        if (action == BootAction.NONE) return
        val start = Intent(context, CameraService::class.java).setAction(START_AFTER_BOOT)
        if (action == BootAction.START) {
            try {
                context.startForegroundService(start)
                return
            } catch (_: IllegalStateException) {
                // Some devices restrict even legacy foreground starts.
            } catch (_: SecurityException) { return }
        }
        val tap = PendingIntent.getForegroundService(context, ID, start,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.camera)
            .setContentTitle(context.getString(R.string.boot_title))
            .setContentText(context.getString(R.string.boot_body))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.start), tap).build())
            .build()
        try { manager.notify(ID, notification) } catch (_: SecurityException) { /* permission revoked */ }
    }

    companion object {
        const val START_AFTER_BOOT = "delta.camera.AFTER_BOOT"
        const val ID = 43
        private const val CHANNEL = "startup"
        private const val KEY = "boot_camera"

        fun enabled(context: Context) =
            context.getSharedPreferences("camera", Context.MODE_PRIVATE).getBoolean(KEY, false)

        fun setEnabled(context: Context, value: Boolean) {
            context.getSharedPreferences("camera", Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
            if (!value) context.getSystemService(NotificationManager::class.java).cancel(ID)
        }

        fun notificationsReady(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.boot_setting), NotificationManager.IMPORTANCE_DEFAULT))
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE &&
                manager.getNotificationChannel(CameraService.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}
