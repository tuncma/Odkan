package com.odkan.android.agent.runtime.tools

import com.odkan.android.agent.runtime.input.AiAccessibilityService
import com.odkan.android.agent.runtime.input.ScreenPerceptionState
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

internal fun schema(
    properties: Map<String, JSONObject> = emptyMap(),
    required: List<String> = emptyList()
): JSONObject = JSONObject().apply {
    put("type", "OBJECT")
    put("properties", JSONObject().apply {
        properties.forEach { (k, v) -> put(k, v) }
    })
    if (required.isNotEmpty()) {
        put("required", JSONArray(required))
    }
}

internal fun prop(type: String, description: String): JSONObject = JSONObject().apply {
    put("type", type)
    put("description", description)
}

internal fun trEn(tr: String, en: String): String =
    if (com.odkan.android.agent.settings.AgentPreferences.appLanguageFlow.value == "tr") tr else en

internal fun formatScreenDom(state: ScreenPerceptionState): JSONObject {
    val sb = StringBuilder()
    state.elements.take(65).forEach { el ->
        val flags = buildList {
            if (el.clickable) add("clk")
            if (el.editable) add("edit")
            if (el.scrollable) add("scr")
            if (el.checkable) add(if (el.checked) "on" else "off")
        }.joinToString(",")
        val cx = (el.bounds[0] + el.bounds[2]) / 2
        val cy = (el.bounds[1] + el.bounds[3]) / 2
        sb.append("#").append(el.id)
        if (flags.isNotEmpty()) sb.append(" [").append(flags).append("]")
        sb.append(" @").append(cx).append(",").append(cy)
        if (!el.text.isNullOrBlank()) sb.append(" \"").append(el.text.replace("\n", " ")).append("\"")
        if (!el.desc.isNullOrBlank() && el.desc != el.text) sb.append(" (").append(el.desc.replace("\n", " ")).append(")")
        if (!el.stateDesc.isNullOrBlank() && el.stateDesc != el.text) sb.append(" [").append(el.stateDesc.replace("\n", " ")).append("]")
        if (!el.viewId.isNullOrBlank()) sb.append(" <").append(el.viewId.substringAfterLast('/')).append(">")
        sb.append('\n')
    }
    return JSONObject().apply {
        put("pkg", state.rootPackage)
        put("count", state.elements.size)
        if (state.isCanvasOrEmpty) put("empty", true)
        if (state.isLoading) put("loading", true)
        put("dom", sb.toString().trimEnd())
    }
}

internal fun captureCompactScreenDom(ctx: ToolExecutionContext): JSONObject {
    return formatScreenDom(ctx.accessibilityService.extractScreenState(ctx.targetDisplayId))
}

/**
 * Ekranda yükleniyor göstergesi (ProgressBar) varsa, arayüz henüz güncellenmeye devam ediyorsa
 * veya arama sonucu gibi düşük öğeli ara ekranda kalındıysa içerik oturana kadar kısa süre bekler.
 */
suspend fun captureSettledScreenDom(
    ctx: ToolExecutionContext,
    initialDelayMs: Long = 300L,
    maxExtraWaitMs: Long = 1600L,
    previousUiHash: String? = null
): JSONObject {
    if (initialDelayMs > 0L) delay(initialDelayMs)
    var state = ctx.accessibilityService.extractScreenState(ctx.targetDisplayId)
    var lastSeenHash = state.uiHash
    var waited = 0L
    val stepMs = 200L

    while (waited < maxExtraWaitMs) {
        val recentlyChanged = (System.currentTimeMillis() - AiAccessibilityService.lastWindowChangeMs) < 350L
        val sparselyLoaded = state.elements.size <= 4 && (!state.isCanvasOrEmpty || waited < 1000L)
        val waitingForPostInputChange = previousUiHash != null &&
            state.uiHash == previousUiHash &&
            waited < 1000L
        if (!state.isLoading && !recentlyChanged && !sparselyLoaded && !waitingForPostInputChange) {
            break
        }
        delay(stepMs)
        waited += stepMs
        val nextState = ctx.accessibilityService.extractScreenState(ctx.targetDisplayId)
        val hashChangedSinceLastPoll = nextState.uiHash != lastSeenHash
        lastSeenHash = nextState.uiHash
        state = nextState
        if (hashChangedSinceLastPoll) {
            continue
        }
    }
    return formatScreenDom(state)
}
