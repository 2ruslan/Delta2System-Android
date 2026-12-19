package delta2.system.delta2system

import deltamotion.DeltaMotion
import java.nio.ByteBuffer

const val SIDE = DeltaMotion.SIDE
const val CELLS = SIDE * SIDE

data class MotionSample(
    val mask: ByteArray, val changed: Int, val streak: Int, val events: Int,
    val rotation: Int, val mirror: Boolean, val width: Int, val height: Int,
    val threshold: Int, val fps: Float
) {
    fun active(i: Int) = mask[i shr 3].toInt() and (1 shl (i and 7)) != 0
}

// CameraX applies the same ViewPort to both surfaces. Rotate the cropped Y plane
// clockwise, then mirror in display coordinates for the front camera.
fun mapPoint(x: Float, y: Float, rotation: Int, mirror: Boolean): Pair<Float, Float> {
    val (u, v) = when (rotation) {
        90 -> 1f - y to x
        180 -> 1f - x to 1f - y
        270 -> y to 1f - x
        else -> x to y
    }
    return (if (mirror) 1f - u else u) to v
}

fun boundary(index: Int, pixels: Int): Float =
    ((index * pixels + SIDE - 1) / SIDE).toFloat() / pixels

class MotionEngine(private val width: Int, private val height: Int, private val front: Boolean) {
    private val detector = DeltaMotion(width, height)
    private val bits = ByteArray(DeltaMotion.MASK_BYTES)
    private var started = -1L
    private var last = -1L
    private var fps = 0f
    private var streak = 0
    private var events = 0
    private var previousLevel = 4
    private var previousThreshold = 0
    var due = 0L
        private set

    fun sample(y: ByteBuffer, stride: Int, now: Long, rotation: Int, threshold: Int, sensitivity: Int = 4): MotionSample {
        require(threshold in 1..CELLS)
        if (started < 0) started = now
        detector.setSensitivity(sensitivity)
        if (previousLevel != sensitivity) streak = 0
        previousLevel = sensitivity
        val changed = detector.update(y, stride, now - started, bits)
        if (last >= 0 && now > last) {
            val rate = 1000f / (now - last)
            fps = if (fps == 0f) rate else fps * 0.8f + rate * 0.2f
        }
        last = now
        // Keep AB1 Slow's adaptive model intact when changing the event threshold.
        if (threshold != previousThreshold) streak = 0
        previousThreshold = threshold
        val wasMoving = streak == 2
        streak = if (changed < threshold) 0 else minOf(2, streak + 1)
        if (!wasMoving && streak == 2) events++
        due = now + if (streak == 1) 100 else 400
        return MotionSample(bits.copyOf(), changed, streak, events, rotation, front,
            width, height, threshold, fps)
    }
}
