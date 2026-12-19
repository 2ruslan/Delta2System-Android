package delta2.system.delta2system

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.lifecycle.*

class CameraService : LifecycleService(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    inner class LocalBinder : Binder() { val service get() = this@CameraService }
    private val binder = LocalBinder()
    private val prefs by lazy { getSharedPreferences("camera", MODE_PRIVATE) }
    val bot by lazy {
        ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[BotModel::class.java]
    }
    val session by lazy { PreviewSession(this, bot) }
    private val remote by lazy { RemoteCamera(applicationContext, session, { front }, ::flip) }
    var front by mutableStateOf(false)
        private set
    var running by mutableStateOf(true)
        private set
    var background by mutableStateOf(false)
        private set
    private var visible = false
    private var display: PreviewView? = null
    private var active = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val handler = Handler(Looper.getMainLooper())
    private var startedAt = 0L
    private var lastStatus = 0
    private var renewAt = 0L
    private val watchdog = object : Runnable {
        override fun run() {
            if (!background) return
            val now = SystemClock.elapsedRealtime()
            val state = monitorState(now, startedAt, session.lastFrameAt, session.failed)
            val manager = getSystemService(NotificationManager::class.java)
            if (state == MonitorState.STOP || !manager.areNotificationsEnabled() ||
                manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
                stopCamera()
                if (manager.areNotificationsEnabled()) {
                    manager.notify(ERROR_ID, notification(R.string.monitor_failed, error = true))
                }
                return
            }
            val title = if (state == MonitorState.LIVE) R.string.background_title else R.string.monitor_starting
            if (title != lastStatus) {
                manager.notify(42, notification(title))
                lastStatus = title
            }
            // Renew only while frames are arriving. A stalled service cannot hold the CPU forever.
            if (state == MonitorState.LIVE && now >= renewAt) {
                wakeLock?.acquire(60_000L)
                renewAt = now + 30_000L
            }
            handler.postDelayed(this, 2_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        front = prefs.getBoolean("front", false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    fun show(view: PreviewView) {
        display = view
        visible = true
        sync()
    }

    fun hide(view: PreviewView) {
        if (view !== display) return
        display = null
        visible = false
        sync()
    }

    private fun sync() {
        val want = running && (visible || background)
        if (want && !active) {
            active = true
            session.start(front, display) { flip() }
        } else if (!want && active) {
            active = false
            session.stop()
        } else if (want) session.display(display)
        val controller = if (visible || background) remote else null
        if (bot.remote !== controller) bot.attach(controller)
    }

    fun flip() {
        front = !front
        prefs.edit().putBoolean("front", front).apply()
        if (active) restart()
    }

    fun restart() {
        startedAt = SystemClock.elapsedRealtime()
        getSystemService(NotificationManager::class.java).cancel(ERROR_ID)
        session.stop()
        active = false
        running = true
        sync()
    }

    fun stopCamera() {
        getSystemService(NotificationManager::class.java).cancel(BootReceiver.ID)
        running = false
        disableBackground()
    }

    fun disableBackground() {
        background = false
        handler.removeCallbacks(watchdog)
        sync()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(title: Int, error: Boolean = false): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, CameraService::class.java)
            .setAction(STOP), flags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.camera)
            .setContentTitle(getString(title))
            .setContentText(getString(when (title) {
                R.string.monitor_failed -> R.string.background_error
                R.string.monitor_starting -> R.string.starting
                else -> R.string.background_text
            }))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(!error)
            .setAutoCancel(error)
            .apply { if (!error) addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build()) }
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == STOP) {
            stopCamera()
            return START_NOT_STICKY
        }
        val boot = intent?.action == BootReceiver.START_AFTER_BOOT &&
            BootReceiver.enabled(this) && BootReceiver.notificationsReady(this) &&
            checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!boot && (intent?.action != START || !running || !visible)) {
            if (!background) stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            startedAt = SystemClock.elapsedRealtime()
            lastStatus = R.string.monitor_starting
            val initial = notification(lastStatus)
            if (Build.VERSION.SDK_INT >= 30)
                startForeground(42, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
            else startForeground(42, initial)
            getSystemService(NotificationManager::class.java).cancel(ERROR_ID)
            if (wakeLock == null) {
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Delta2System:Camera")
                    .apply { setReferenceCounted(false); acquire(30_000L) }
            }
            getSystemService(NotificationManager::class.java).cancel(BootReceiver.ID)
            running = true
            background = true
            sync()
            renewAt = 0L
            handler.removeCallbacks(watchdog)
            handler.post(watchdog)
        } catch (_: RuntimeException) {
            disableBackground()
            Toast.makeText(this, R.string.background_error, Toast.LENGTH_LONG).show()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchdog)
        wakeLock?.let { if (it.isHeld) it.release() }
        bot.attach(null)
        session.release()
        viewModelStore.clear()
        super.onDestroy()
    }

    companion object {
        private const val ERROR_ID = 44
        const val START = "delta.camera.START"
        const val STOP = "delta.camera.STOP"
        const val CHANNEL = "monitoring"
    }
}
