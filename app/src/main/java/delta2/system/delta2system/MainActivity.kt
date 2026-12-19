package delta2.system.delta2system

import android.Manifest
import android.app.NotificationManager
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

class MainActivity : ComponentActivity() {
    internal var monitor by mutableStateOf<CameraService?>(null)
        private set
    private lateinit var preview: PreviewView
    private var resumed = false
    private var allowed by mutableStateOf(false)
    private var bound = false
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            monitor = (binder as CameraService.LocalBinder).service
            updateVisibility()
        }
        override fun onServiceDisconnected(name: ComponentName) { monitor = null }
    }

    private fun updateVisibility() {
        allowed = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (resumed && allowed) monitor?.show(preview) else monitor?.hide(preview)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateVisibility()
    }

    override fun onPause() {
        resumed = false
        monitor?.hide(preview)
        super.onPause()
    }

    override fun onDestroy() {
        if (bound) unbindService(connection)
        monitor = null
        super.onDestroy()
    }

    private fun startMonitoring() {
        val notifications = getSystemService(NotificationManager::class.java)
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(CameraService.CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            Toast.makeText(this, R.string.notify_access, Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            return
        }
        try {
            startForegroundService(Intent(this, CameraService::class.java).setAction(CameraService.START))
        } catch (_: RuntimeException) {
            Toast.makeText(this, R.string.background_error, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        bound = bindService(Intent(this, CameraService::class.java), connection, BIND_AUTO_CREATE)
        setContent {
            val service = monitor ?: return@setContent
            val prefs = remember { getSharedPreferences("camera", MODE_PRIVATE) }
            var boot by remember { mutableStateOf(BootReceiver.enabled(this)) }
            var prompt by remember { mutableStateOf<Int?>(null) }
            var bootPermission by rememberSaveable { mutableStateOf(false) }
            fun enableBoot() {
                if (BootReceiver.notificationsReady(this)) {
                    BootReceiver.setEnabled(this, true)
                    boot = true
                } else {
                    Toast.makeText(this, R.string.notify_access, Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                }
            }
            var asked by rememberSaveable { mutableStateOf(false) }
            var grid by rememberSaveable { mutableStateOf(prefs.getBoolean("grid", false)) }
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                asked = true
                updateVisibility()
            }
            val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                if (bootPermission) {
                    bootPermission = false
                    if (it) enableBoot() else Toast.makeText(this, R.string.notify_access, Toast.LENGTH_LONG).show()
                } else if (it) {
                    // Permission dialogs may deliver the result before onResume.
                    lifecycleScope.launch { lifecycle.withResumed { startMonitoring() } }
                } else Toast.makeText(this, R.string.notify_access, Toast.LENGTH_LONG).show()
            }
            prompt?.let { title ->
                val isBoot = title == R.string.boot_setting
                val bot = service.bot
                val info = stringResource(when {
                    !isBoot -> R.string.consent_background
                    Build.VERSION.SDK_INT >= 30 -> R.string.boot_modern
                    else -> R.string.boot_legacy
                })
                val sharing = sharingNotice(bot, bot.enabled, bot.control)
                ConsentDialog(title, listOf(info, sharing).filter { it.isNotEmpty() }.joinToString("\n\n"),
                    dismiss = { prompt = null },
                    accept = {
                        prompt = null
                        if (Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            bootPermission = isBoot
                            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else if (isBoot) enableBoot() else startMonitoring()
                    })
            }
            val settings = !allowed && asked &&
                !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
            CameraScreen(
                service.session, allowed, settings, service.running, service.front, grid,
                boot = boot, changeBoot = {
                    if (it && !service.bot.busy) prompt = R.string.boot_setting
                    else if (it) Toast.makeText(this, R.string.starting, Toast.LENGTH_SHORT).show()
                    else {
                        BootReceiver.setEnabled(this, false)
                        boot = false
                    }
                },
                preview = preview, background = service.background,
                changeBackground = { on ->
                    if (!on) service.disableBackground()
                    else if (!service.bot.busy) prompt = R.string.background_mode
                    else Toast.makeText(this, R.string.starting, Toast.LENGTH_SHORT).show()
                },
                switchLens = service::flip,
                toggleGrid = {
                    grid = !grid
                    prefs.edit().putBoolean("grid", grid).apply()
                },
                action = {
                    when {
                        settings -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")))
                        !allowed -> permission.launch(Manifest.permission.CAMERA)
                        service.session.failed || !service.running -> service.restart()
                        else -> service.stopCamera()
                    }
                }
            )
        }
    }
}
