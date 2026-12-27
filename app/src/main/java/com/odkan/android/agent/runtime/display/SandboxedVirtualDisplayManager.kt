package com.odkan.android.agent.runtime.display

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import com.odkan.android.agent.runtime.privileged.UniversalExecutionManager
import java.io.ByteArrayOutputStream

class SandboxedVirtualDisplayManager(
    private val context: Context,
    private val executionManager: UniversalExecutionManager,
    val width: Int = 1080,
    val height: Int = 2400,
    val densityDpi: Int = 420
) {
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    var displayId: Int = -1
        private set

    val displayMetrics: DisplayMetricsSpec
        get() = DisplayMetricsSpec(
            widthPx = width,
            heightPx = height,
            densityDpi = densityDpi
        )

    val coordinateNormalizer = CoordinateNormalizer(displayMetrics)

    fun initialize(): Int {
        if (displayId != -1) return displayId

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)

        // Rootless güvenlik uyumu: VIRTUAL_DISPLAY_FLAG_PUBLIC sistem izni gerektirir.
        // Bu nedenle tam izolasyonlu VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY kullanılır.
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY

        virtualDisplay = displayManager.createVirtualDisplay(
            "Odkan_VirtualDisplay",
            width,
            height,
            densityDpi,
            imageReader?.surface,
            flags
        )

        displayId = virtualDisplay?.display?.displayId ?: -1

        // İkincil ekranda yeniden boyutlandırma zorlaması
        executionManager.runPrivileged("settings put global force_resizable_activities 1")

        return displayId
    }

    fun launchAppOnVirtualDisplay(packageName: String, activityPath: String? = null): Boolean {
        if (displayId == -1) initialize()
        if (displayId == -1) return false

        val componentName = if (activityPath != null) {
            "$packageName/$activityPath"
        } else {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            launchIntent?.component?.flattenToShortString() ?: "$packageName/.MainActivity"
        }

        // AOSP uyumlu aktivite başlatma (AOSP monkey komutunda --display parametresi bulunmaz)
        val command = "am start -n $componentName --display $displayId -f 0x10000000"
        val result = executionManager.runPrivileged(command)
        return result.isSuccess
    }

    fun captureFrameAsWebP(): ByteArray? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null

        var bitmap: Bitmap? = null
        var croppedBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null

        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * width

            bitmap = Bitmap.createBitmap(
                width + rowPadding / pixelStride,
                height,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)

            // Row-stride padding varsa keserek asıl ekran çözünürlüğünü normalize et
            croppedBitmap = if (rowPadding > 0) {
                Bitmap.createBitmap(bitmap, 0, 0, width, height)
            } else {
                bitmap
            }

            val outputStream = ByteArrayOutputStream()
            // 540p / yarı boyutlu WebP sıkıştırması (Düşük gecikmeli LLM aktarımı)
            scaledBitmap = Bitmap.createScaledBitmap(
                croppedBitmap,
                540,
                (540f * (height.toFloat() / width.toFloat())).toInt(),
                true
            )
            scaledBitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 75, outputStream)

            outputStream.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            image.close()
            try {
                if (croppedBitmap != null && croppedBitmap != bitmap) {
                    croppedBitmap.recycle()
                }
                bitmap?.recycle()
                scaledBitmap?.recycle()
            } catch (_: Exception) {}
        }
    }

    fun release() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        displayId = -1
    }
}
