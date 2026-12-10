@file:Suppress("DEPRECATION")
package bd.hvps.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.Camera
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** Bounded platform-camera fallback while CameraX artifacts are unavailable in the build cache. */
class CameraPreview(
    context: Context,
    private val error: (String) -> Unit,
    private val onFrame: (ByteArray, Int, Int, Long) -> Unit = { _, _, _, _ -> }
) : SurfaceView(context), SurfaceHolder.Callback {
    private var camera: Camera? = null
    private var busy = false
    private var lastFrame = 0L
    var frameIntervalMs = 150L

    init { holder.addCallback(this) }

    override fun surfaceCreated(h: SurfaceHolder) {
        try {
            val info = Camera.CameraInfo()
            val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
                Camera.getCameraInfo(it, info)
                info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: throw IllegalStateException("Rear camera unavailable")
            val cam = Camera.open(id)
            camera = cam
            cam.setDisplayOrientation(info.orientation)
            val p = cam.parameters
            val size = p.supportedPictureSizes.filter { it.width <= 1600 }.maxByOrNull { it.width }
                ?: p.supportedPictureSizes.minBy { it.width }
            p.setPictureSize(size.width, size.height)
            p.jpegQuality = 72
            p.setRotation(info.orientation)
            p.previewFormat = ImageFormat.NV21
            val preview = p.supportedPreviewSizes.filter { it.width <= 1280 }
                .minByOrNull { abs(it.width.toDouble() / it.height - 4.0 / 3) }
                ?: p.supportedPreviewSizes.minBy { it.width }
            p.setPreviewSize(preview.width, preview.height)
            val parentView=parent as? android.view.View
            val frameWidth=parentView?.width?:width
            val frameHeight=parentView?.height?:height
            if(frameWidth>0 && frameHeight>0){
                val ratio=if(info.orientation%180==0)preview.width.toFloat()/preview.height else preview.height.toFloat()/preview.width
                val croppedWidth=maxOf(frameWidth,(frameHeight*ratio).toInt())
                val croppedHeight=maxOf(frameHeight,(frameWidth/ratio).toInt())
                layoutParams=android.widget.FrameLayout.LayoutParams(croppedWidth,croppedHeight,android.view.Gravity.CENTER)
            }
            if (p.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) == true)
                p.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            cam.parameters = p
            cam.setPreviewDisplay(h)
            val bufferSize = preview.width * preview.height * 3 / 2
            repeat(2) { cam.addCallbackBuffer(ByteArray(bufferSize)) }
            cam.setPreviewCallbackWithBuffer { data, device ->
                try {
                    val timestamp = SystemClock.elapsedRealtime()
                    if (camera === device && data != null && timestamp - lastFrame >= frameIntervalMs) {
                        lastFrame = timestamp
                        val width = minOf(320, preview.width)
                        val height = (preview.height * width / preview.width).coerceAtLeast(60)
                        val gray = ByteArray(width * height)
                        for (y in 0 until height) {
                            val row = (y * preview.height / height) * preview.width
                            for (x in 0 until width) gray[y * width + x] = data[row + x * preview.width / width]
                        }
                        onFrame(gray, width, height, timestamp)
                    }
                } finally {
                    if (camera === device && data != null) runCatching { device.addCallbackBuffer(data) }
                }
            }
            cam.startPreview()
        } catch (e: Exception) {
            release()
            error("Camera unavailable. Open the map.")
        }
    }

    fun capture(done: (ByteArray) -> Unit): Boolean {
        val cam = camera
        if (cam == null || busy) return false
        busy = true
        return try {
            cam.takePicture(null, null) { bytes, device ->
                busy = false
                if (camera === device) {
                    runCatching { device.startPreview() }
                    if (bytes == null) error("Capture failed. Retry.")
                    else done(bytes)
                }
            }
            true
        } catch (e: RuntimeException) {
            busy = false
            error("Capture failed. Retry.")
            false
        }
    }

    fun release() {
        val cam = camera
        camera = null
        busy = false
        runCatching { cam?.setPreviewCallbackWithBuffer(null) }
        runCatching { cam?.release() }
    }

    override fun surfaceDestroyed(h: SurfaceHolder) = release()
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, height: Int) {}

    companion object {
        /** Run on the inference executor. Reject invalid captures and bound upload memory. */
        fun compress(jpeg: ByteArray): ByteArray {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
            require(options.outWidth > 0 && options.outHeight > 0) { "Unreadable camera image" }
            if (jpeg.size <= 2_000_000 && maxOf(options.outWidth, options.outHeight) <= 1600 &&
                jpeg.size >= 3 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte() && jpeg[2] == 0xff.toByte()) return jpeg
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > 1600) sample *= 2
            val image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("Unreadable camera image")
            return try {
                val out = ByteArrayOutputStream()
                for (q in intArrayOf(72, 55, 40)) {
                    out.reset()
                    require(image.compress(Bitmap.CompressFormat.JPEG, q, out)) { "Image compression failed" }
                    if (out.size() <= 2_000_000) return out.toByteArray()
                }
                error("Capture exceeds upload limit")
            } finally { image.recycle() }
        }
    }
}
