package delta2.system.delta2system

import android.graphics.BitmapFactory
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BotDeviceTest {
    @Test fun encryptedSettingsRoundTrip() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "delta.test.only"
        val vault = BotVault(context, alias)
        val token = "test-secret-do-not-send"
        try {
            vault.save(BotLink(token, "TestBot", Recipient(5000000001L, "test")), true)
            val raw = context.getSharedPreferences(alias, 0).getString("link", "")!!
            assertFalse(raw.contains(token))
            val (link, enabled) = BotVault(context, alias).load()!!
            assertTrue(enabled)
            assertEquals(token, link.token)
            assertEquals(5000000001L, link.recipient.id)
        } finally { vault.clear() }
        assertNull(vault.load())
    }

    // Requires a moving virtual scene and camera permission. No bot or network.
    @Test fun motionProducesDecodableJpeg() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provider = ProcessCameraProvider.getInstance(context).get(20, TimeUnit.SECONDS)
        val worker = Executors.newSingleThreadExecutor()
        val ready = CountDownLatch(1)
        var bytes: ByteArray? = null
        var delta = 0
        val analysis = ImageAnalysis.Builder().build()
        analysis.setAnalyzer(worker, MotionAnalyzer(false, { 1 }, { true }, { image, count ->
            if (ready.count > 0) {
                bytes = image
                delta = count
                ready.countDown()
            }
        }, publish = {}))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                screen.onActivity {
                    provider.unbindAll()
                    provider.bindToLifecycle(it, CameraSelector.DEFAULT_BACK_CAMERA, analysis)
                }
                assertTrue("No motion in virtual scene", ready.await(30, TimeUnit.SECONDS))
                val jpeg = checkNotNull(bytes)
                assertTrue(delta > 0)
                assertEquals(255, jpeg[0].toInt() and 255)
                assertEquals(216, jpeg[1].toInt() and 255)
                val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                assertTrue(bitmap.width > 0 && bitmap.height > 0)
                bitmap.recycle()
            }
        } finally {
            analysis.clearAnalyzer()
            worker.shutdown()
        }
    }
}
