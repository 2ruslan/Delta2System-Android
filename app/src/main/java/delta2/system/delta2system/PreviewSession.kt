package delta2.system.delta2system

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference
import androidx.core.view.doOnLayout
import java.util.concurrent.Executors
import deltamotion.DeltaMotion
import android.widget.Toast
import androidx.camera.core.ViewPort
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer

class PreviewSession(private val owner: CameraService, val bot: BotModel) {
    private var view: PreviewView? = null
    private var viewPort: ViewPort? = null
    private var rotation = 0
    private var revision = 0
    private var lens = false
    private var fallback: () -> Unit = {}
    var failed by mutableStateOf(false)
        private set
    var streaming by mutableStateOf(false)
        private set
    var torch by mutableStateOf(false)
        private set
    var hasFlash by mutableStateOf(false)
        private set
    var canSwitch by mutableStateOf(false)
        private set

    private val executor = ContextCompat.getMainExecutor(owner)
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private val prefs = owner.getSharedPreferences("camera", 0)
    var threshold by mutableIntStateOf(prefs.getInt("delta", DeltaMotion.THRESHOLD).coerceIn(1, CELLS))
        private set
    @Volatile private var limit = threshold
    var sample by mutableStateOf<MotionSample?>(null)
        private set
    var analysisError by mutableStateOf(false)
        private set
    private var analysis: ImageAnalysis? = null
    private val worker = Executors.newSingleThreadExecutor()

    private val request = AtomicReference<CompletableDeferred<ByteArray?>?>(null)
    var sensitivity by mutableIntStateOf(prefs.getInt("sensitivity", 4))
        private set
    @Volatile private var level = sensitivity

    fun setSensitivityLevel(value: Int) {
        sensitivity = value.coerceIn(1, 8)
        level = sensitivity
        prefs.edit().putInt("sensitivity", sensitivity).apply()
    }

    suspend fun snapshot(): ByteArray? {
        val result = CompletableDeferred<ByteArray?>()
        if (!request.compareAndSet(null, result)) return null
        return try { withTimeoutOrNull(4000) { result.await() } }
        finally { request.compareAndSet(result, null) }
    }

    fun changeThreshold(value: Int) {
        val next = value.coerceIn(1, CELLS)
        if (next == threshold) return
        limit = next
        threshold = next
        prefs.edit().putInt("delta", next).apply()
    }

    fun release() {
        stop()
        worker.shutdown()
    }

    @Volatile private var generation = 0
    private val torchObserver = Observer<Int> { torch = it == TorchState.ON }
    private val stateObserver = Observer<CameraState> { state ->
        if (state.error != null) {
            Log.w("DeltaCamera", "Camera error ${state.error?.code}")
            unavailable()
        } else if (state.type == CameraState.Type.OPEN) failed = false
    }

    var lastFrameAt = 0L
        private set

    private fun unavailable() {
        failed = true
        streaming = false
        bot.cameraReady(false)
    }

    fun start(front: Boolean, surface: PreviewView?, onFallback: () -> Unit) {
        generation++
        lens = front
        fallback = onFallback
        failed = false
        view = surface
        refresh()
    }

    fun display(surface: PreviewView?) {
        if (view === surface) return
        view = surface
        refresh()
    }

    private fun refresh() {
        val serial = ++revision
        val target = view
        if (target == null) {
            bind(lens, generation, serial)
        } else target.doOnLayout {
            if (serial != revision) return@doOnLayout
            viewPort = target.viewPort
            rotation = target.display?.rotation ?: 0
            bind(lens, generation, serial)
        }
    }

    private fun bind(front: Boolean, token: Int, serial: Int) {
        val future = ProcessCameraProvider.getInstance(owner)
        future.addListener({
            if (token != generation || serial != revision) return@addListener
            try {
                val source = future.get()
                provider = source
                val backLens = CameraSelector.DEFAULT_BACK_CAMERA
                val frontLens = CameraSelector.DEFAULT_FRONT_CAMERA
                val backAvailable = source.hasCamera(backLens)
                val frontAvailable = source.hasCamera(frontLens)
                canSwitch = backAvailable && frontAvailable
                if (!backAvailable && !frontAvailable) {
                    unavailable()
                    return@addListener
                }
                if (if (front) !frontAvailable else !backAvailable) {
                    fallback()
                    return@addListener
                }
                val screen = view
                val restoreTorch = torch
                camera?.cameraInfo?.apply {
                    torchState.removeObserver(torchObserver)
                    cameraState.removeObserver(stateObserver)
                }
                // Keep the detector, its background model and the sensor crop during a
                // screen transition. A hidden PreviewView has no usable Surface.
                source.unbind(*listOfNotNull(preview, analysis).toTypedArray())
                preview = screen?.let { target ->
                    Preview.Builder().setTargetRotation(rotation).build().apply {
                        setSurfaceProvider(target.surfaceProvider)
                    }
                }
                val frames = analysis ?: ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(rotation)
                    .build()
                // Capture the authorization before JPEG encoding on the analysis thread.
                var permit: PhotoPermit? = null
                if (analysis == null) frames.setAnalyzer(worker, MotionAnalyzer(front, { limit }, {
                    permit = bot.autoPermit
                    token == generation && permit != null
                },
                    { bytes, delta ->
                        val captured = permit
                        executor.execute {
                            if (token == generation) bot.enqueue(bytes, delta, captured)
                        }
                    }, sensitivity = { level }, request = request) { result ->
                    executor.execute {
                        if (token == generation) {
                            if (result == null) {
                                streaming = false
                                bot.cameraReady(false)
                            } else if (!failed) {
                                lastFrameAt = android.os.SystemClock.elapsedRealtime()
                                streaming = true
                                bot.cameraReady(true)
                            }
                            sample = result
                            analysisError = result == null
                        }
                    }
                })
                analysis = frames
                val group = UseCaseGroup.Builder().apply {
                    viewPort?.let { setViewPort(it) }
                    preview?.let { addUseCase(it) }
                    addUseCase(frames)
                }.build()
                val bound = source.bindToLifecycle(owner, if (front) frontLens else backLens, group)
                camera = bound
                hasFlash = bound.cameraInfo.hasFlashUnit()
                bound.cameraInfo.cameraState.observe(owner, stateObserver)
                bound.cameraInfo.torchState.observe(owner, torchObserver)
                if (restoreTorch && hasFlash) bound.cameraControl.enableTorch(true)

            } catch (e: Exception) {
                Log.e("DeltaCamera", "Preview failed", e)
                unavailable()
            }
        }, executor)
    }

    fun toggleTorch() {
        val token = generation
        val result = camera?.cameraControl?.enableTorch(!torch) ?: return
        result.addListener({
            if (generation == token) {
                try { result.get() } catch (_: Exception) {
                    Toast.makeText(owner, R.string.torch_error, Toast.LENGTH_SHORT).show()
                }
            }
        }, executor)
    }

    fun stop() {
        generation++
        lastFrameAt = 0L
        bot.cameraReady(false)
        request.getAndSet(null)?.complete(null)
        revision++
        view = null

        camera?.cameraInfo?.apply {
            torchState.removeObserver(torchObserver)
            cameraState.removeObserver(stateObserver)
        }
        analysis?.clearAnalyzer()
        provider?.unbind(*listOfNotNull(preview, analysis).toTypedArray())
        analysis = null
        sample = null
        analysisError = false
        camera = null
        preview = null
        streaming = false
        hasFlash = false
        torch = false
        canSwitch = false
        failed = false
    }
}
