package com.odkan.android.agent.runtime.input

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.SparseArray
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.coroutines.resume

@Serializable
data class CompactUiNode(
    val id: Int,
    val viewId: String? = null,
    val className: String,
    val text: String? = null,
    val desc: String? = null,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val bounds: List<Int> // [left, top, right, bottom]
)

@Serializable
data class ScreenPerceptionState(
    val displayId: Int,
    val rootPackage: String,
    val elements: List<CompactUiNode>,
    val uiHash: String,
    val isCanvasOrEmpty: Boolean
)

class AiAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AiAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // İkincil ekrandan Display 0'a sıçrayan pencerelerin tespiti vb.
    }

    override fun onInterrupt() {
        // Servis kesintisi
    }

    /**
     * Hedef ekrandaki (displayId) aktif pencerenin tüm etkileşimli öğelerini
     * tokenize edilmiş sıkıştırılmış bir DOM ağacına ve UI hash'ine dönüştürür.
     * IPC Hafifletmesi: Alt düğümlerde tekrar tekrar Binder IPC (refresh) çağrısı yapılmaz.
     */
    fun extractScreenState(targetDisplayId: Int): ScreenPerceptionState {
        val rootNode = findRootNodeForDisplay(targetDisplayId)
        if (rootNode == null) {
            return ScreenPerceptionState(
                displayId = targetDisplayId,
                rootPackage = "",
                elements = emptyList(),
                uiHash = "EMPTY_TREE",
                isCanvasOrEmpty = true
            )
        }

        // Sadece kök düğüm için tekil Binder IPC yenilemesi
        try {
            rootNode.refresh()
        } catch (_: Exception) {}

        val elements = mutableListOf<CompactUiNode>()
        var counter = 1
        val packageName = rootNode.packageName?.toString() ?: ""

        val rawHashBuilder = StringBuilder()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return

            val isImportant = node.isClickable || node.isEditable || node.isScrollable ||
                    !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()

            if (isImportant && node.isVisibleToUser) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)

                val compactNode = CompactUiNode(
                    id = counter++,
                    viewId = node.viewIdResourceName,
                    className = node.className?.toString()?.substringAfterLast('.') ?: "View",
                    text = node.text?.toString()?.take(80),
                    desc = node.contentDescription?.toString()?.take(80),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    bounds = listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                )
                elements.add(compactNode)

                rawHashBuilder.append("${compactNode.id}:${compactNode.className}:${compactNode.text}:${compactNode.desc};")
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                traverse(child)
            }
        }

        traverse(rootNode)

        val uiHash = if (rawHashBuilder.isNotEmpty()) {
            sha256(rawHashBuilder.toString())
        } else {
            "CANVAS_OR_BLANK"
        }

        return ScreenPerceptionState(
            displayId = targetDisplayId,
            rootPackage = packageName,
            elements = elements,
            uiHash = uiHash,
            isCanvasOrEmpty = elements.isEmpty()
        )
    }

    fun findRootNodeForDisplay(targetDisplayId: Int): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val allDisplays: SparseArray<List<AccessibilityWindowInfo>> = windowsOnAllDisplays
            val displayWindows = allDisplays.get(targetDisplayId)
            if (!displayWindows.isNullOrEmpty()) {
                val targetWindow = displayWindows.firstOrNull { it.isFocused }
                    ?: displayWindows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    ?: displayWindows.first()
                return targetWindow.root
            }
        }
        // API 21-29 (Android 9 dahil): aktif uygulama veya tam ekran reklam/dialog penceresini yakala
        val appWindows = windows
        if (!appWindows.isNullOrEmpty()) {
            val topAppWindow = appWindows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null }
                .maxByOrNull { it.layer }
            if (topAppWindow?.root != null) {
                return topAppWindow.root
            }
        }
        return rootInActiveWindow
    }

    /**
     * Düğüm tabanlı doğrudan tıklama icrası (Tüm Android sürümlerinde koordinat bağımsız çalışır)
     */
    fun clickNode(targetDisplayId: Int, elementId: Int): Boolean {
        val root = findRootNodeForDisplay(targetDisplayId) ?: return false
        var targetNode: AccessibilityNodeInfo? = null
        var counter = 1

        fun find(node: AccessibilityNodeInfo?) {
            if (node == null || targetNode != null) return
            val isImportant = node.isClickable || node.isEditable || node.isScrollable ||
                    !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
            if (isImportant && node.isVisibleToUser) {
                if (counter++ == elementId) {
                    targetNode = node
                    return
                }
            }
            for (i in 0 until node.childCount) {
                find(node.getChild(i))
            }
        }

        find(root)

        val node = targetNode ?: return false

        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }

        var parent = node.parent
        while (parent != null) {
            if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            parent = parent.parent
        }

        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /**
     * Sanal klavye açılmasını engelleyerek doğrudan düğüme metin enjekte eder.
     */
    fun injectTextToNode(targetDisplayId: Int, elementId: Int, text: String): Boolean {
        val root = findRootNodeForDisplay(targetDisplayId) ?: return false
        var targetNode: AccessibilityNodeInfo? = null
        var counter = 1

        fun find(node: AccessibilityNodeInfo?) {
            if (node == null || targetNode != null) return
            val isImportant = node.isClickable || node.isEditable || node.isScrollable ||
                    !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
            if (isImportant && node.isVisibleToUser) {
                if (counter++ == elementId) {
                    targetNode = node
                    return
                }
            }
            for (i in 0 until node.childCount) {
                find(node.getChild(i))
            }
        }

        find(root)

        val node = targetNode ?: return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    /**
     * Android 11+ (API 30+, örn. S24 Ultra) cihazlarda sıkıştırılmış JPEG ekran görüntüsü alır.
     */
    suspend fun captureScreenshotBase64(targetDisplayId: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null
        }

        return suspendCancellableCoroutine { continuation ->
            try {
                takeScreenshot(
                    targetDisplayId,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            var rawBitmap: Bitmap? = null
                            var scaledBitmap: Bitmap? = null
                            try {
                                val hwBuffer = screenshot.hardwareBuffer
                                rawBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                hwBuffer.close()

                                if (rawBitmap == null) {
                                    if (continuation.isActive) continuation.resume(null)
                                    return
                                }

                                val maxWidth = 720
                                scaledBitmap = if (rawBitmap.width > maxWidth) {
                                    val ratio = maxWidth.toFloat() / rawBitmap.width.toFloat()
                                    val targetHeight = (rawBitmap.height * ratio).toInt().coerceAtLeast(1)
                                    Bitmap.createScaledBitmap(rawBitmap, maxWidth, targetHeight, true)
                                } else {
                                    rawBitmap
                                }

                                val baos = ByteArrayOutputStream()
                                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 50, baos)
                                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                if (continuation.isActive) continuation.resume(b64)
                            } catch (_: Exception) {
                                if (continuation.isActive) continuation.resume(null)
                            } finally {
                                if (scaledBitmap != null && scaledBitmap !== rawBitmap) {
                                    scaledBitmap.recycle()
                                }
                                rawBitmap?.recycle()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                )
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
