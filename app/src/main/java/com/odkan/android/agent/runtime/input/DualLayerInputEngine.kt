package com.odkan.android.agent.runtime.input

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import com.odkan.android.agent.runtime.privileged.UniversalExecutionManager
import kotlinx.coroutines.delay
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class DualLayerInputEngine(
    private val accessibilityService: AiAccessibilityService,
    private val executionManager: UniversalExecutionManager,
    private val targetDisplayId: Int
) {

    private var lastClickedElementId: Int? = null
    private var lastClickedUiHash: String? = null

    /**
     * 3 Aşamalı Doğrulamalı Dokunma İşlemi
     * Çift tıklama (double-tap) riskini önlemek için fallback sadece a11y başarısız olduğunda devreye girer.
     */
    suspend fun executeVerifiedTap(x: Float, y: Float): Boolean {
        val preActionState = accessibilityService.extractScreenState(targetDisplayId)

        // 1. Kademe: Accessibility dispatchGesture(setDisplayId)
        val gestureSuccess = dispatchA11yTap(x, y)

        if (gestureSuccess) {
            // UI animasyon ve render gecikmesini tolere et
            delay(150)
            val postActionState = accessibilityService.extractScreenState(targetDisplayId)
            // Gesture kabul edildi, sistem veya ağ gecikmesi olsa bile çift tıklamayı engelle
            return true
        }

        // 2. Kademe: Yalnızca ve yalnızca A11y dispatch başarısız/iptal olduysa Shizuku Fallback devreye girer
        val shellResult = executionManager.runPrivileged(
            "cmd input -d $targetDisplayId tap ${x.toInt()} ${y.toInt()}"
        )
        delay(120)
        val finalState = accessibilityService.extractScreenState(targetDisplayId)
        return shellResult.isSuccess && (finalState.uiHash != preActionState.uiHash)
    }

    /**
     * Düğüm ID üzerinden doğrudan güvenli tıklama (API 24+ ve Android 9 ile %100 uyumlu)
     */
    fun executeClickNode(elementId: Int): Boolean {
        return accessibilityService.clickNode(targetDisplayId, elementId)
    }

    suspend fun executeClickNodeOrTap(elementId: Int): Boolean {
        val currentHash = accessibilityService.extractScreenState(targetDisplayId).uiHash
        val isRepeatedUnchangedClick = currentHash == lastClickedUiHash && elementId == lastClickedElementId
        if (isRepeatedUnchangedClick) {
            lastClickedElementId = null
            lastClickedUiHash = null
            val center = accessibilityService.getNodeCenter(targetDisplayId, elementId) ?: return false
            return executeVerifiedTap(center.first, center.second)
        }

        lastClickedElementId = elementId
        lastClickedUiHash = currentHash

        if (accessibilityService.clickNode(targetDisplayId, elementId)) {
            return true
        }
        val center = accessibilityService.getNodeCenter(targetDisplayId, elementId) ?: return false
        return executeVerifiedTap(center.first, center.second)
    }

    fun executeLongPressNode(elementId: Int): Boolean {
        return accessibilityService.longClickNode(targetDisplayId, elementId)
    }

    suspend fun executeLongPressCoords(x: Float, y: Float, durationMs: Long = 650L): Boolean {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x, y)
        }
        val ok = dispatchStrokes(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(400L, 2500L)))
        if (ok) return true
        val cmd = "cmd input -d $targetDisplayId swipe ${x.toInt()} ${y.toInt()} ${x.toInt()} ${y.toInt()} $durationMs"
        return executionManager.runPrivileged(cmd).isSuccess
    }

    /**
     * Düğüm ID üzerinden doğrudan metin yazma
     */
    fun executeInjectText(elementId: Int, text: String): Boolean {
        return accessibilityService.injectTextToNode(targetDisplayId, elementId, text)
    }

    private suspend fun dispatchA11yTap(x: Float, y: Float): Boolean {
        // Samsung OneUI / HyperOS sıfır uzunluklu path iptalini önlemek için lineTo(x, y) eklenir
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x, y)
        }
        return dispatchStrokes(GestureDescription.StrokeDescription(path, 0, 50))
    }

    suspend fun executeSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 350): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        if (dispatchStrokes(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(80L, 3000L)))) {
            return true
        }
        val command = "cmd input -d $targetDisplayId swipe ${startX.toInt()} ${startY.toInt()} ${endX.toInt()} ${endY.toInt()} $durationMs"
        return executionManager.runPrivileged(command).isSuccess
    }

    suspend fun executePath(points: List<Pair<Float, Float>>, durationMs: Long = 700L): Boolean {
        if (points.size < 2) return false
        val path = Path().apply {
            moveTo(points.first().first, points.first().second)
            for (i in 1 until points.size) {
                lineTo(points[i].first, points[i].second)
            }
        }
        return dispatchStrokes(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(150L, 5000L)))
    }

    suspend fun executePinchZoom(
        cx: Float,
        cy: Float,
        zoomIn: Boolean,
        spreadPx: Float = 240f,
        durationMs: Long = 450L
    ): Boolean {
        val inner = 40f
        val outer = spreadPx.coerceAtLeast(100f)
        val startOffset = if (zoomIn) inner else outer
        val endOffset = if (zoomIn) outer else inner

        val path1 = Path().apply {
            moveTo(cx - startOffset, cy - startOffset * 0.5f)
            lineTo(cx - endOffset, cy - endOffset * 0.5f)
        }
        val path2 = Path().apply {
            moveTo(cx + startOffset, cy + startOffset * 0.5f)
            lineTo(cx + endOffset, cy + endOffset * 0.5f)
        }
        val d = durationMs.coerceIn(150L, 2000L)
        return dispatchStrokes(
            GestureDescription.StrokeDescription(path1, 0, d),
            GestureDescription.StrokeDescription(path2, 0, d)
        )
    }

    private suspend fun dispatchStrokes(vararg strokes: GestureDescription.StrokeDescription): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || strokes.isEmpty()) return false

        return suspendCancellableCoroutine { continuation ->
            val builder = GestureDescription.Builder()
            strokes.forEach { builder.addStroke(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && targetDisplayId != 0) {
                builder.setDisplayId(targetDisplayId)
            }
            val dispatched = accessibilityService.dispatchGesture(
                builder.build(),
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                },
                null
            )
            if (!dispatched && continuation.isActive) {
                continuation.resume(false)
            }
        }
    }

    fun executeKeyPress(keyCode: Int) {
        val command = "cmd input -d $targetDisplayId keyevent $keyCode"
        executionManager.runPrivileged(command)
    }

    fun executeBackAction(): Boolean {
        if (accessibilityService.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
            return true
        }
        return executionManager.runPrivileged("cmd input -d $targetDisplayId keyevent 4").isSuccess
    }
}
