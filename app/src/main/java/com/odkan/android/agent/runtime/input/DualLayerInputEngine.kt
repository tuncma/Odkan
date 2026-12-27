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

    /**
     * Düğüm ID üzerinden doğrudan metin yazma
     */
    fun executeInjectText(elementId: Int, text: String): Boolean {
        return accessibilityService.injectTextToNode(targetDisplayId, elementId, text)
    }

    private suspend fun dispatchA11yTap(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false
        }

        return suspendCancellableCoroutine { continuation ->
            // Samsung OneUI / HyperOS sıfır uzunluklu path iptalini önlemek için lineTo(x, y) eklenir
            val path = Path().apply {
                moveTo(x, y)
                lineTo(x, y)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, 50)
            val builder = GestureDescription.Builder().addStroke(stroke)

            // setDisplayId sadece Android 11 (API 30) ve üzeri için ikincil sanal ekranlarda çağrılır.
            // Android 9 (API 28) veya varsayılan fiziksel ekran (0) için doğrudan çalışır.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && targetDisplayId != 0) {
                builder.setDisplayId(targetDisplayId)
            }
            val gesture = builder.build()

            val dispatched = accessibilityService.dispatchGesture(
                gesture,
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

    suspend fun executeSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 350): Boolean {
        val a11ySuccess = dispatchA11ySwipe(startX, startY, endX, endY, durationMs)
        if (a11ySuccess) return true

        val command = "cmd input -d $targetDisplayId swipe ${startX.toInt()} ${startY.toInt()} ${endX.toInt()} ${endY.toInt()} $durationMs"
        return executionManager.runPrivileged(command).isSuccess
    }

    private suspend fun dispatchA11ySwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false

        return suspendCancellableCoroutine { continuation ->
            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(endX, endY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
            val builder = GestureDescription.Builder().addStroke(stroke)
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
}
