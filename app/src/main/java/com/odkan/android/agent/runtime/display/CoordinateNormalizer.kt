package com.odkan.android.agent.runtime.display

import android.graphics.Rect

data class DisplayMetricsSpec(
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val rotation: Int = 0,
    val insets: Rect = Rect(0, 0, 0, 0)
)

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

class CoordinateNormalizer(
    private val displaySpec: DisplayMetricsSpec
) {

    /**
     * Multimodal LLM Vision modelinin (örn. 540x1200 WebP) tespit ettiği koordinatı
     * Sanal Ekranın fiziksel piksel uzayına dönüştürür.
     */
    fun visionToDisplayCoordinates(
        visionX: Float,
        visionY: Float,
        visionFrameWidth: Int,
        visionFrameHeight: Int
    ): NormalizedPoint {
        if (visionFrameWidth <= 0 || visionFrameHeight <= 0) {
            return NormalizedPoint(visionX, visionY)
        }

        val scaleX = displaySpec.widthPx.toFloat() / visionFrameWidth.toFloat()
        val scaleY = displaySpec.heightPx.toFloat() / visionFrameHeight.toFloat()

        var mappedX = visionX * scaleX
        var mappedY = visionY * scaleY

        // Insets / Letterbox sınırlarına göre kırpma
        mappedX = mappedX.coerceIn(
            displaySpec.insets.left.toFloat(),
            (displaySpec.widthPx - displaySpec.insets.right).toFloat()
        )
        mappedY = mappedY.coerceIn(
            displaySpec.insets.top.toFloat(),
            (displaySpec.heightPx - displaySpec.insets.bottom).toFloat()
        )

        return NormalizedPoint(mappedX, mappedY)
    }

    /**
     * Düğümün (AccessibilityNodeInfo) mutlak ekran sınırlarının merkez koordinatını hesaplar.
     */
    fun getCenterPointOfBounds(bounds: Rect): NormalizedPoint {
        return NormalizedPoint(
            x = bounds.exactCenterX(),
            y = bounds.exactCenterY()
        )
    }
}
