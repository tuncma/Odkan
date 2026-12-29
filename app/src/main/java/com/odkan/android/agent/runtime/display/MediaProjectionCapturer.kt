package com.odkan.android.agent.runtime.display

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.odkan.android.agent.ui.MainActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * Bitmap'i en fazla 720px genişliğe ölçekleyip sıkıştırılmış JPEG Base64'e çevirir.
 */
internal fun encodeBitmapToJpegBase64(
    rawBitmap: Bitmap,
    maxWidth: Int = 720,
    quality: Int = 55
): String {
    var scaledBitmap: Bitmap? = null
    return try {
        scaledBitmap = if (rawBitmap.width > maxWidth) {
            val ratio = maxWidth.toFloat() / rawBitmap.width.toFloat()
            val targetHeight = (rawBitmap.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(rawBitmap, maxWidth, targetHeight, true)
        } else {
            rawBitmap
        }
        val baos = ByteArrayOutputStream()
        scaledBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    } finally {
        if (scaledBitmap != null && scaledBitmap !== rawBitmap) {
            scaledBitmap.recycle()
        }
    }
}

/**
 * Android 9 / 10 (< API 30) cihazlarda AccessibilityService.takeScreenshot olmadığında
 * MediaProjection üzerinden tek karelik ekran görüntüsü yakalar.
 */
object MediaProjectionCapturer {

    @Volatile
    private var activeProjection: MediaProjection? = null

    @Volatile
    private var pendingConsentDeferred: CompletableDeferred<Boolean>? = null

    fun hasProjection(): Boolean = activeProjection != null

    fun createConsentIntent(context: Context): Intent {
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        return mpm.createScreenCaptureIntent()
    }

    fun onConsentResult(context: Context, resultCode: Int, data: Intent?) {
        val granted = resultCode == Activity.RESULT_OK && data != null
        if (granted && data != null) {
            try {
                val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                activeProjection?.stop()
                activeProjection = mpm.getMediaProjection(resultCode, data)
            } catch (_: Exception) {
                activeProjection = null
            }
        }
        pendingConsentDeferred?.complete(activeProjection != null)
        pendingConsentDeferred = null
    }

    suspend fun ensureProjection(context: Context): Boolean {
        if (activeProjection != null) return true
        val deferred = CompletableDeferred<Boolean>()
        pendingConsentDeferred = deferred
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_REQUEST_SCREEN_CAPTURE, true)
        }
        context.startActivity(intent)
        return withTimeoutOrNull(20_000L) { deferred.await() } == true
    }

    suspend fun captureScreenBase64(context: Context): String? {
        if (!ensureProjection(context)) return null
        val projection = activeProjection ?: return null

        return withContext(Dispatchers.Default) {
            val dm = context.resources.displayMetrics
            val width = dm.widthPixels.coerceAtLeast(320)
            val height = dm.heightPixels.coerceAtLeast(480)
            val density = dm.densityDpi

            var imageReader: ImageReader? = null
            var virtualDisplay: VirtualDisplay? = null
            var rawBitmap: Bitmap? = null
            try {
                imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                virtualDisplay = projection.createVirtualDisplay(
                    "OdkanScreenCapture",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.surface,
                    null,
                    Handler(Looper.getMainLooper())
                )

                var image = imageReader.acquireLatestImage()
                var tries = 0
                while (image == null && tries < 15) {
                    delay(80)
                    image = imageReader.acquireLatestImage()
                    tries++
                }
                if (image == null) return@withContext null

                image.use { img ->
                    val plane = img.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val paddedBitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    paddedBitmap.copyPixelsFromBuffer(buffer)
                    rawBitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
                    if (rawBitmap !== paddedBitmap) paddedBitmap.recycle()
                }

                rawBitmap?.let { encodeBitmapToJpegBase64(it) }
            } catch (_: Exception) {
                null
            } finally {
                rawBitmap?.recycle()
                try { virtualDisplay?.release() } catch (_: Exception) {}
                try { imageReader?.close() } catch (_: Exception) {}
            }
        }
    }

    fun release() {
        try { activeProjection?.stop() } catch (_: Exception) {}
        activeProjection = null
    }
}
