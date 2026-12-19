package delta2.system.delta2system

import deltamotion.DeltaMotion
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class MotionEngineTest {
    @Test fun paddedCroppedPlaneConfirmsOnceAndClears() {
        val y = ByteBuffer.allocateDirect(32 * 32)
        y.position(33)
        val engine = MotionEngine(28, 28, false)
        fun read(ms: Long) = engine.sample(y, 32, ms, 0, 4)
        val initial = read(0)
        assertEquals(0, initial.changed)
        val cells = listOf(0, 7, 8, 783)
        for (i in cells) y.put(33 + i / 28 * 32 + i % 28, 100)
        val first = read(2400)
        assertEquals(4, first.changed)
        assertEquals(cells, (0 until CELLS).filter(first::active))
        assertEquals(1, first.streak)
        assertEquals(2500L, engine.due)
        assertEquals(2, read(2500).streak)
        assertEquals(2900L, engine.due)
        assertEquals(1, read(2900).events)
        for (i in cells) y.put(33 + i / 28 * 32 + i % 28, 0)
        assertEquals(0, read(3300).streak)
        assertTrue(first.active(783))
        assertFalse(initial.active(0))
        assertEquals(33, y.position())
    }

    @Test fun thresholdChangeResetsConfirmationButKeepsModel() {
        val y = ByteBuffer.allocate(CELLS)
        val engine = MotionEngine(28, 28, true)
        fun read(ms: Long, limit: Int) = engine.sample(y, 28, ms, 90, limit)
        read(0, 1)
        y.put(0, 120)
        assertEquals(1, read(400, 1).streak)
        assertEquals(0, read(500, 2).streak)
        assertEquals(1, read(900, 1).streak)
        assertEquals(1, read(1000, 1).events)
    }

    @Test fun defaultGateMatchesUpstream() {
        val engine = MotionEngine(28, 28, false)
        val original = DeltaMotion(28, 28)
        val pixels = ByteArray(CELLS)
        var time = 0L
        for (n in listOf(0,3,4,4,10,0,0,5,5,0,784,784)) {
            pixels.fill(0)
            pixels.fill(110,0,n)
            val result = engine.sample(ByteBuffer.wrap(pixels), 28, time, 0, 4)
            assertEquals(original.update(pixels, 28, time, null), result.changed)
            assertEquals(original.moving(), result.streak == 2)
            assertEquals(original.nextDelayMs().toLong(), engine.due - time)
            time = engine.due
        }
    }

    @Test fun gridRotatesBeforeMirroring() {
        val corners = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
        for ((i, corner) in corners.withIndex()) {
            assertEquals(corner, mapPoint(0f, 0f, i * 90, false))
            assertEquals(1f - corner.first to corner.second, mapPoint(0f, 0f, i * 90, true))
        }
        assertEquals(12f / 320, boundary(1, 320), 0f)
        assertEquals(1f, boundary(28, 321), 0f)
    }
}
