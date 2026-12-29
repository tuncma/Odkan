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
import com.odkan.android.agent.runtime.display.encodeBitmapToJpegBase64
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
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
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val stateDesc: String? = null,
    val bounds: List<Int> // [left, top, right, bottom]
)

@Serializable
data class ScreenPerceptionState(
    val displayId: Int,
    val rootPackage: String,
    val elements: List<CompactUiNode>,
    val uiHash: String,
    val isCanvasOrEmpty: Boolean,
    val isLoading: Boolean = false
)

class AiAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AiAccessibilityService? = null
            private set

        @Volatile
        var lastWindowChangeMs: Long = 0L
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
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            lastWindowChangeMs = System.currentTimeMillis()
        }
    }

    override fun onInterrupt() {
        // Servis kesintisi
    }

    private fun sanitizeLabel(cs: CharSequence?, maxLen: Int = 80): String? {
        val str = cs?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (str.equals("NONE", ignoreCase = true) || str.equals("null", ignoreCase = true)) return null
        return str.take(maxLen)
    }

    private fun refreshContainerIfNeeded(node: AccessibilityNodeInfo) {
        val rawClass = node.className?.toString().orEmpty()
        if (rawClass.contains("RecyclerView", ignoreCase = true) ||
            rawClass.contains("ListView", ignoreCase = true) ||
            rawClass.contains("Layout", ignoreCase = true) ||
            rawClass.contains("ScrollView", ignoreCase = true) ||
            rawClass.contains("ViewGroup", ignoreCase = true)
        ) {
            try {
                node.refresh()
            } catch (_: Exception) {}
        }
    }

    private fun isNodeImportant(node: AccessibilityNodeInfo): Boolean {
        return node.isClickable || node.isEditable || node.isScrollable ||
            node.isCheckable || sanitizeLabel(node.text) != null || sanitizeLabel(node.contentDescription) != null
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
        var hasProgressBar = false

        val rawHashBuilder = StringBuilder()

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node !== rootNode) {
                refreshContainerIfNeeded(node)
            }

            val rawClass = node.className?.toString().orEmpty()
            if (node.isVisibleToUser && rawClass.contains("ProgressBar", ignoreCase = true)) {
                hasProgressBar = true
            }

                val stateDescStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    sanitizeLabel(node.stateDescription, 40)
                } else {
                    null
                }

            if (isNodeImportant(node) && node.isVisibleToUser) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)

                val cleanViewId = sanitizeLabel(node.viewIdResourceName, 120)
                val cleanText = sanitizeLabel(node.text, 80)
                val cleanDesc = sanitizeLabel(node.contentDescription, 80)

                val compactNode = CompactUiNode(
                    id = counter++,
                    viewId = cleanViewId,
                    className = rawClass.substringAfterLast('.').ifEmpty { "View" },
                    text = cleanText,
                    desc = cleanDesc,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    checkable = node.isCheckable,
                    checked = node.isChecked,
                    stateDesc = stateDescStr,
                    bounds = listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                )
                elements.add(compactNode)

                rawHashBuilder.append("${compactNode.id}:${compactNode.className}:${compactNode.text}:${compactNode.desc}:${compactNode.checked}:${compactNode.stateDesc};")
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
            isCanvasOrEmpty = elements.isEmpty(),
            isLoading = hasProgressBar
        )
    }

    fun findRootNodeForDisplay(targetDisplayId: Int): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val allDisplays: SparseArray<List<AccessibilityWindowInfo>> = windowsOnAllDisplays
            val displayWindows = allDisplays.get(targetDisplayId)
            if (!displayWindows.isNullOrEmpty()) {
                val targetWindow = displayWindows.firstOrNull { it.isFocused && it.root != null }
                    ?: displayWindows.firstOrNull { it.isActive && it.root != null }
                    ?: displayWindows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null }
                    ?: displayWindows.firstOrNull { it.root != null }
                if (targetWindow?.root != null) return targetWindow.root
            }
        }
        // API 21-29 (Android 9 dahil): önce aktif/odaklı uygulama penceresini veya rootInActiveWindow'u tercih et
        val appWindows = windows
        if (!appWindows.isNullOrEmpty()) {
            val activeAppWindow = appWindows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null && (it.isActive || it.isFocused) }
                .maxByOrNull { it.layer }
            if (activeAppWindow?.root != null) {
                return activeAppWindow.root
            }
        }
        val activeRoot = rootInActiveWindow
        if (activeRoot != null) {
            return activeRoot
        }
        if (!appWindows.isNullOrEmpty()) {
            val topAppWindow = appWindows
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null }
                .maxByOrNull { it.layer }
            if (topAppWindow?.root != null) {
                return topAppWindow.root
            }
        }
        return null
    }

    private fun findElementById(targetDisplayId: Int, elementId: Int): AccessibilityNodeInfo? {
        val root = findRootNodeForDisplay(targetDisplayId) ?: return null
        try {
            root.refresh()
        } catch (_: Exception) {}
        var targetNode: AccessibilityNodeInfo? = null
        var counter = 1

        fun find(node: AccessibilityNodeInfo?) {
            if (node == null || targetNode != null) return
            if (node !== root) {
                refreshContainerIfNeeded(node)
            }
            if (isNodeImportant(node) && node.isVisibleToUser) {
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
        return targetNode
    }

    fun getNodeCenter(targetDisplayId: Int, elementId: Int): Pair<Float, Float>? {
        val node = findElementById(targetDisplayId, elementId) ?: return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.isEmpty) return null
        return rect.exactCenterX() to rect.exactCenterY()
    }

    /**
     * Düğüm tabanlı doğrudan tıklama icrası (Tüm Android sürümlerinde koordinat bağımsız çalışır)
     */
    fun clickNode(targetDisplayId: Int, elementId: Int): Boolean {
        val node = findElementById(targetDisplayId, elementId) ?: return false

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
     * Düğüm tabanlı uzun basma icrası.
     */
    fun longClickNode(targetDisplayId: Int, elementId: Int): Boolean {
        val node = findElementById(targetDisplayId, elementId) ?: return false

        if (node.isLongClickable && node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
            return true
        }

        var parent = node.parent
        while (parent != null) {
            if (parent.isLongClickable && parent.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return true
            }
            parent = parent.parent
        }

        return node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
    }

    fun isElementEditable(targetDisplayId: Int, elementId: Int): Boolean {
        val node = findElementById(targetDisplayId, elementId) ?: return false
        return node.isEditable || findEditableDescendant(node) != null
    }

    /**
     * Sanal klavye açılmasını engelleyerek doğrudan düğüme metin enjekte eder.
     */
    fun injectTextToNode(targetDisplayId: Int, elementId: Int, text: String): Boolean {
        val node = findElementById(targetDisplayId, elementId) ?: return false
        val target = if (node.isEditable) node else findEditableDescendant(node) ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    private fun findEditableDescendant(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findEditableDescendant(node.getChild(i))
            if (found != null) return found
        }
        return null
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
                            try {
                                val hwBuffer = screenshot.hardwareBuffer
                                rawBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                hwBuffer.close()

                                if (rawBitmap == null) {
                                    if (continuation.isActive) continuation.resume(null)
                                    return
                                }

                                val b64 = encodeBitmapToJpegBase64(rawBitmap, maxWidth = 720, quality = 50)
                                if (continuation.isActive) continuation.resume(b64)
                            } catch (_: Exception) {
                                if (continuation.isActive) continuation.resume(null)
                            } finally {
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
