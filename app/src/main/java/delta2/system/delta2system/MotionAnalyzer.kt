package delta2.system.delta2system

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicReference
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

class MotionAnalyzer(private val front: Boolean, private val threshold: () -> Int,
                     private val enabled: () -> Boolean,
                     private val onPhoto: (ByteArray?, Int) -> Unit,
                     private val sensitivity: () -> Int = { 4 },
                     private val request: AtomicReference<CompletableDeferred<ByteArray?>?> = AtomicReference(),
                     private val publish: (MotionSample?) -> Unit) : ImageAnalysis.Analyzer {
    private var engine: MotionEngine? = null
    private var width = 0
    private var height = 0
    private var lastEvent = 0
    private var error = false

    override fun analyze(image: ImageProxy) {
        try {
            request.getAndSet(null)?.let { pending ->
                val jpeg = try { motionJpeg(image, front) } catch (_: Exception) { null }
                pending.complete(jpeg)
            }
            val now = SystemClock.elapsedRealtime()
            if (now < (engine?.due ?: 0L)) return
            val crop = image.cropRect
            val plane = image.planes[0]
            require(plane.pixelStride == 1)
            if (engine == null || width != crop.width() || height != crop.height()) {
                width = crop.width()
                height = crop.height()
                lastEvent = 0
                engine = MotionEngine(width, height, front)
            }
            val y = plane.buffer.duplicate()
            y.position(y.position() + crop.top * plane.rowStride + crop.left)
            val sample = engine!!.sample(y, plane.rowStride, now, image.imageInfo.rotationDegrees, threshold(), sensitivity())
            publish(sample)
            if (sample.events != lastEvent) {
                lastEvent = sample.events
                if (enabled()) {
                    val jpeg = try { motionJpeg(image, front) } catch (_: Exception) { null }
                    onPhoto(jpeg, sample.changed)
                }
            }
            error = false
        } catch (e: RuntimeException) {
            if (!error) {
                Log.e("DeltaCamera", "Analysis failed", e)
                publish(null)
                error = true
            }
        } finally {
            image.close()
        }
    }
}
