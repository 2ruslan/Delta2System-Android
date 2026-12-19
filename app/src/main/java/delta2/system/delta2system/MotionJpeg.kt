package delta2.system.delta2system

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream

// Called on the analysis worker only for the frame confirming a new event.
fun motionJpeg(image: ImageProxy, front: Boolean): ByteArray {
    val frame = image.toBitmap()
    val crop = image.cropRect
    val transform = Matrix().apply {
        setRotate(image.imageInfo.rotationDegrees.toFloat())
        if (front) postScale(-1f, 1f)
    }
    try {
        val photo = Bitmap.createBitmap(frame, crop.left, crop.top, crop.width(), crop.height(), transform, false)
        try {
            val out = ByteArrayOutputStream()
            check(photo.compress(Bitmap.CompressFormat.JPEG, 88, out))
            return out.toByteArray()
        } finally {
            if (photo !== frame) photo.recycle()
        }
    } finally {
        frame.recycle()
    }
}
