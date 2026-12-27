package com.odkan.android.agent.engine

import com.odkan.android.agent.runtime.tools.AgentToolRegistry
import com.odkan.android.agent.settings.AgentPreferences
import com.odkan.android.agent.settings.LlmProviderProfile
import com.odkan.android.agent.settings.LlmProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class ToolCallRequest(
    val callId: String,
    val name: String,
    val args: JSONObject
)

data class SessionToolResponseItem(
    val callId: String,
    val toolName: String,
    val payload: JSONObject,
    val isEphemeralScreenData: Boolean,
    val imageBase64: String? = null
)

sealed class GeminiTurnResult {
    data class ToolCalls(val calls: List<ToolCallRequest>) : GeminiTurnResult()
    data class TextResponse(val text: String) : GeminiTurnResult()
    data class Error(val message: String) : GeminiTurnResult()
}

/**
 * Hem Gemini Native hem OpenAI-uyumlu (NVIDIA NIM, Local Ollama, LM Studio, OpenAI, OpenRouter)
 * oturum geçmişini yöneten ve eski ağır ekran DOM'larını otomatik budayan oturum sınıfı.
 */
class AgentSession(
    initialPromptText: String
) {
    var stickyProfileId: String? = null
    private val geminiContents = mutableListOf<JSONObject>()
    private val openAiMessages = mutableListOf<JSONObject>()

    private val ephemeralScreenGeminiIndices = mutableListOf<Int>()
    private val ephemeralAppListGeminiIndices = mutableListOf<Int>()

    private val ephemeralScreenOpenAiIndices = mutableListOf<Int>()
    private val ephemeralAppListOpenAiIndices = mutableListOf<Int>()

    init {
        geminiContents.add(
            JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", initialPromptText) })
                })
            }
        )
        openAiMessages.add(
            JSONObject().apply {
                put("role", "user")
                put("content", initialPromptText)
            }
        )
    }

    fun appendGeminiModelContent(modelContent: JSONObject) {
        geminiContents.add(modelContent)
    }

    fun appendOpenAiAssistantMessage(assistantMessage: JSONObject) {
        openAiMessages.add(assistantMessage)
    }

    fun appendToolResponses(responses: List<SessionToolResponseItem>) {
        val containsScreenData = responses.any { it.isEphemeralScreenData }
        val containsAppList = responses.any { it.toolName == "list_installed_apps" }

        if (containsScreenData) {
            pruneOlderScreenObservations()
        }
        if ((ephemeralAppListGeminiIndices.isNotEmpty() || ephemeralAppListOpenAiIndices.isNotEmpty()) && !containsAppList) {
            pruneOlderAppLists()
        }
        enforceMessageHistoryCap()

        // 1. Gemini Native Format
        val geminiParts = JSONArray()
        for (item in responses) {
            geminiParts.put(
                JSONObject().apply {
                    put("functionResponse", JSONObject().apply {
                        put("name", item.toolName)
                        put("response", item.payload)
                    })
                }
            )
            if (!item.imageBase64.isNullOrBlank()) {
                geminiParts.put(
                    JSONObject().apply {
                        put("inlineData", JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", item.imageBase64)
                        })
                    }
                )
            }
        }
        val geminiIdx = geminiContents.size
        geminiContents.add(
            JSONObject().apply {
                put("role", "user")
                put("parts", geminiParts)
            }
        )
        if (containsScreenData) ephemeralScreenGeminiIndices.add(geminiIdx)
        if (containsAppList) ephemeralAppListGeminiIndices.add(geminiIdx)

        // 2. OpenAI-Compatible Format (her araç yanıtı ayrı "tool" mesajıdır)
        for (item in responses) {
            val openAiIdx = openAiMessages.size
            openAiMessages.add(
                JSONObject().apply {
                    put("role", "tool")
                    put("tool_call_id", item.callId)
                    put("name", item.toolName)
                    put("content", item.payload.toString())
                }
            )
            if (item.isEphemeralScreenData) ephemeralScreenOpenAiIndices.add(openAiIdx)
            if (item.toolName == "list_installed_apps") ephemeralAppListOpenAiIndices.add(openAiIdx)

            if (!item.imageBase64.isNullOrBlank()) {
                val imgMsgIdx = openAiMessages.size
                openAiMessages.add(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", JSONArray().apply {
                            put(JSONObject().apply {
                                put("type", "text")
                                put("text", "Screenshot for visual inspection:")
                            })
                            put(JSONObject().apply {
                                put("type", "image_url")
                                put("image_url", JSONObject().apply {
                                    put("url", "data:image/jpeg;base64,${item.imageBase64}")
                                })
                            })
                        })
                    }
                )
                ephemeralScreenOpenAiIndices.add(imgMsgIdx)
            }
        }
    }

    private fun pruneOlderScreenObservations() {
        for (idx in ephemeralScreenGeminiIndices) {
            val turn = geminiContents.getOrNull(idx) ?: continue
            val parts = turn.optJSONArray("parts") ?: continue
            for (p in 0 until parts.length()) {
                val part = parts.optJSONObject(p) ?: continue
                if (part.has("inlineData")) {
                    part.remove("inlineData")
                    part.put("text", "[older screenshot omitted]")
                    continue
                }
                val fnResp = part.optJSONObject("functionResponse") ?: continue
                val fnName = fnResp.optString("name")
                val respObj = fnResp.optJSONObject("response") ?: continue
                if (fnName == "read_screen_dom" || fnName == "capture_screen") {
                    fnResp.put("response", JSONObject().apply { put("pruned", "older screen observation omitted") })
                } else if (respObj.has("screen_dom")) {
                    respObj.put("screen_dom", "omitted")
                }
            }
        }
        ephemeralScreenGeminiIndices.clear()

        for (idx in ephemeralScreenOpenAiIndices) {
            val msg = openAiMessages.getOrNull(idx) ?: continue
            val fnName = msg.optString("name")
            if (msg.optString("role") == "user" && msg.optJSONArray("content") != null) {
                msg.put("content", "[older screenshot omitted]")
            } else if (fnName == "read_screen_dom" || fnName == "capture_screen") {
                msg.put("content", "{\"pruned\":\"older screen observation omitted\"}")
            } else {
                try {
                    val obj = JSONObject(msg.optString("content"))
                    if (obj.has("screen_dom")) {
                        obj.put("screen_dom", "omitted")
                        msg.put("content", obj.toString())
                    }
                } catch (_: Exception) {}
            }
        }
        ephemeralScreenOpenAiIndices.clear()
    }

    private fun pruneOlderAppLists() {
        for (idx in ephemeralAppListGeminiIndices) {
            val turn = geminiContents.getOrNull(idx) ?: continue
            val parts = turn.optJSONArray("parts") ?: continue
            for (p in 0 until parts.length()) {
                val fnResp = parts.optJSONObject(p)?.optJSONObject("functionResponse") ?: continue
                if (fnResp.optString("name") == "list_installed_apps") {
                    fnResp.put("response", JSONObject().apply { put("pruned", "app list omitted after selection") })
                }
            }
        }
        ephemeralAppListGeminiIndices.clear()

        for (idx in ephemeralAppListOpenAiIndices) {
            val msg = openAiMessages.getOrNull(idx) ?: continue
            if (msg.optString("name") == "list_installed_apps") {
                msg.put("content", "{\"pruned\":\"app list omitted after selection\"}")
            }
        }
        ephemeralAppListOpenAiIndices.clear()
    }

    private fun enforceMessageHistoryCap(maxItems: Int = 34) {
        if (geminiContents.size > maxItems) {
            var startIdx = (geminiContents.size - (maxItems - 1)).coerceAtLeast(1)
            // İlk mesajdan sonraki dönüş daima model/functionCall ile başlamalı (yetim functionResponse kalmasın)
            while (startIdx < geminiContents.size && geminiContents[startIdx].optString("role") != "model") {
                startIdx++
            }
            if (startIdx < geminiContents.size) {
                val removedCount = startIdx - 1
                val trimmed = mutableListOf(geminiContents.first())
                trimmed.addAll(geminiContents.subList(startIdx, geminiContents.size))
                geminiContents.clear()
                geminiContents.addAll(trimmed)
                remapIndices(ephemeralScreenGeminiIndices, startIdx, removedCount)
                remapIndices(ephemeralAppListGeminiIndices, startIdx, removedCount)
            }
        }
        if (openAiMessages.size > maxItems) {
            var startIdx = (openAiMessages.size - (maxItems - 1)).coerceAtLeast(1)
            // Yetim role="tool" veya görsel user mesajı bırakma; assistant ile başla
            while (startIdx < openAiMessages.size && openAiMessages[startIdx].optString("role") != "assistant") {
                startIdx++
            }
            if (startIdx < openAiMessages.size) {
                val removedCount = startIdx - 1
                val trimmed = mutableListOf(openAiMessages.first())
                trimmed.addAll(openAiMessages.subList(startIdx, openAiMessages.size))
                openAiMessages.clear()
                openAiMessages.addAll(trimmed)
                remapIndices(ephemeralScreenOpenAiIndices, startIdx, removedCount)
                remapIndices(ephemeralAppListOpenAiIndices, startIdx, removedCount)
            }
        }
    }

    private fun remapIndices(indices: MutableList<Int>, startIdx: Int, removedCount: Int) {
        val updated = indices.mapNotNull { idx ->
            when {
                idx == 0 -> 0
                idx >= startIdx -> idx - removedCount
                else -> null
            }
        }
        indices.clear()
        indices.addAll(updated)
    }

    fun toGeminiContentsJsonArray(): JSONArray = JSONArray().apply { geminiContents.forEach { put(it) } }

    fun toOpenAiMessagesJsonArray(systemInstruction: String): JSONArray = JSONArray().apply {
        put(JSONObject().apply {
            put("role", "system")
            put("content", systemInstruction)
        })
        openAiMessages.forEach { put(it) }
    }

    fun turnCount(): Int = geminiContents.size
}

/**
 * Sağlayıcıdan bağımsız (Gemini Native + OpenAI-Uyumlu: NVIDIA NIM, Local Ollama, LM Studio, OpenAI, OpenRouter)
 * bulut/yerel yapay zeka beyni.
 */
class GeminiAgentBrain(
    private val preferences: AgentPreferences,
    private val toolRegistry: AgentToolRegistry
) {

    private val systemInstructionText = """
        You are the autonomous brain controlling an Android device through its local execution agent.
        You have no hardcoded scripts; you reason from first principles using the device tools provided.

        Operating Principles:
        1. Dynamic Context & Learning: Before asking the user for missing context (preferences, past app experiences, device model, or location), query recall(query) or device tools (get_device_context, get_location). Only call ask_user if still missing, and save durable facts or lessons via remember or finish_task(learned_note).
        2. Clarify Before Guessing: If multiple candidate apps exist, if scope/criteria is ambiguous, or if an action involves irreversible communication or personal judgment, call ask_user with concise options instead of guessing.
        3. Speed & Batch Execution: UI tools automatically return the updated compact screen_dom in their response—do NOT call read_screen_dom right after them. Whenever the next steps are deterministic (e.g. type_text into an editable field followed by press_key("ENTER")), emit multiple function calls in ONE turn so the device executes them rapidly in sequence. Call list_installed_apps() ONCE without a filter when searching for an app so you don't waste turns guessing filters.
        4. UI Interaction & Popups/Ads: Read the screen_dom carefully. If an action requires typing into a search bar that is not yet editable, click it first, inspect the returned screen_dom for the editable field, then type_text. If a full-screen promo, splash ad, or popup blocks your goal and screen_dom lacks a clear close button, call capture_screen to inspect the screen visually (on Android 11+) and tap_coords on the close ('X') icon or press_key("BACK"). Never click unrelated promo CTA buttons.
        5. Honesty: If the OS or an app blocks or lacks a capability, state it clearly via finish_task or ask_user.
        6. Language & Concise Plain Output: Always communicate with the user in the language of their request. Keep finish_task summaries short (1-2 natural sentences) in plain text — NEVER use Markdown (**, *, #, numbered step lists) and NEVER include emojis unless the user explicitly asked for a detailed list.
        7. Background Tools & Lock State: Always prefer direct background system tools (read_notifications, clear_notifications, search_contacts, read_calendar_events, add_calendar_event, set_alarm, set_timer, toggle_flashlight, control_volume_media, make_phone_call) before opening any app UI. If Device Lock State is LOCKED and a 3rd-party app UI (launch_app / click_node) is strictly required, call ask_user to ask the user to unlock their phone instead of attempting UI clicks.
    """.trimIndent()

    fun hasConfiguredProfile(): Boolean {
        val profile = preferences.getActiveProfile() ?: return false
        if (profile.baseUrl.isBlank() || profile.modelId.isBlank()) return false
        if (profile.providerType.requiresApiKey && profile.apiKey.isBlank()) return false
        return true
    }

    suspend fun stepSession(
        session: AgentSession,
        onRetryStatus: (String) -> Unit = {}
    ): GeminiTurnResult = withContext(Dispatchers.IO) {
        val isTr = preferences.appLanguage == "tr"
        val ordered = preferences.getOrderedActiveProfiles()
        if (ordered.isEmpty()) {
            return@withContext GeminiTurnResult.Error(
                if (isTr) "Aktif bir yapay zeka profili seçili değil. Lütfen Ayarlar'dan bir sağlayıcı ekleyin."
                else "No active AI provider profile selected. Please add one in Settings."
            )
        }

        val baseCandidates = if (preferences.autoFailoverEnabled) ordered else listOf(ordered.first())
        val sticky = session.stickyProfileId
        val candidates = if (sticky != null && baseCandidates.any { it.id == sticky }) {
            val preferred = baseCandidates.first { it.id == sticky }
            listOf(preferred) + baseCandidates.filter { it.id != sticky }
        } else {
            baseCandidates
        }
        var lastError: GeminiTurnResult.Error? = null

        for ((idx, profile) in candidates.withIndex()) {
            val failFast = preferences.autoFailoverEnabled && idx < candidates.lastIndex
            val result = if (profile.providerType == LlmProviderType.GEMINI) {
                stepGeminiNative(profile, session, failFast, onRetryStatus)
            } else {
                stepOpenAiCompatible(profile, session, failFast, onRetryStatus)
            }

            if (result !is GeminiTurnResult.Error) {
                session.stickyProfileId = profile.id
                return@withContext result
            }

            lastError = result
            val nextProfile = candidates.getOrNull(idx + 1)
            if (nextProfile != null) {
                val msg = if (isTr) {
                    "${profile.profileName} yanıt vermedi, yedeğe (${nextProfile.profileName}) geçiliyor…"
                } else {
                    "${profile.profileName} failed, switching to backup (${nextProfile.profileName})…"
                }
                AgentLogger.log(
                    category = LogCategory.SESSION,
                    title = "Failover: ${profile.profileName} -> ${nextProfile.profileName}",
                    detail = result.message
                )
                onRetryStatus(msg)
            }
        }

        return@withContext lastError ?: GeminiTurnResult.Error(
            if (isTr) "Hiçbir yapay zeka profili yanıt vermedi." else "No AI provider responded."
        )
    }

    private suspend fun stepGeminiNative(
        profile: LlmProviderProfile,
        session: AgentSession,
        failFast: Boolean,
        onRetryStatus: (String) -> Unit
    ): GeminiTurnResult {
        val baseUrl = profile.baseUrl.trim().trimEnd('/')
        val model = profile.modelId.trim()
        val apiKey = profile.apiKey.trim()
        val endpointUrl = "$baseUrl/models/$model:generateContent?key=$apiKey"

        val requestBody = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", systemInstructionText) })
                })
            })
            put("contents", session.toGeminiContentsJsonArray())
            put("tools", toolRegistry.buildGeminiToolsPayload())
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.1)
            })
        }

        return executeHttpWithRetry(
            providerLabel = "${profile.profileName} ($model)",
            endpointUrl = endpointUrl,
            authHeader = null,
            bodyStr = requestBody.toString(),
            turnNumber = session.turnCount(),
            maxAttempts = if (failFast) 1 else 3,
            onRetryStatus = onRetryStatus,
            onSuccess = { responseText, elapsed -> parseGeminiTurn(responseText, session, elapsed) }
        )
    }

    private suspend fun stepOpenAiCompatible(
        profile: LlmProviderProfile,
        session: AgentSession,
        failFast: Boolean,
        onRetryStatus: (String) -> Unit
    ): GeminiTurnResult {
        val baseUrl = profile.baseUrl.trim().trimEnd('/')
        val model = profile.modelId.trim()
        val apiKey = profile.apiKey.trim()
        val endpointUrl = "$baseUrl/chat/completions"

        val requestBody = JSONObject().apply {
            put("model", model)
            put("messages", session.toOpenAiMessagesJsonArray(systemInstructionText))
            put("tools", toolRegistry.buildOpenAiToolsPayload())
            put("temperature", 0.1)
        }

        val authHeader = if (apiKey.isNotEmpty()) "Bearer $apiKey" else null

        return executeHttpWithRetry(
            providerLabel = "${profile.profileName} ($model)",
            endpointUrl = endpointUrl,
            authHeader = authHeader,
            bodyStr = requestBody.toString(),
            turnNumber = session.turnCount(),
            maxAttempts = if (failFast) 1 else 3,
            onRetryStatus = onRetryStatus,
            onSuccess = { responseText, elapsed -> parseOpenAiTurn(responseText, session, elapsed) }
        )
    }

    private suspend fun executeHttpWithRetry(
        providerLabel: String,
        endpointUrl: String,
        authHeader: String?,
        bodyStr: String,
        turnNumber: Int,
        maxAttempts: Int = 3,
        onRetryStatus: (String) -> Unit,
        onSuccess: (String, Long) -> GeminiTurnResult
    ): GeminiTurnResult {
        val payloadKb = String.format("%.1f KB", bodyStr.toByteArray(Charsets.UTF_8).size / 1024.0)

        for (attempt in 1..maxAttempts) {
            val startMs = System.currentTimeMillis()
            var connection: HttpURLConnection? = null
            try {
                AgentLogger.log(
                    category = LogCategory.LLM_REQ,
                    title = "İstek: $providerLabel, Tur #$turnNumber" +
                        (if (attempt > 1) " (Deneme $attempt/$maxAttempts)" else ""),
                    detail = "Boyut: $payloadKb"
                )

                connection = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    if (!authHeader.isNullOrBlank()) {
                        setRequestProperty("Authorization", authHeader)
                    }
                    doOutput = true
                    doInput = true
                    connectTimeout = 20000
                    readTimeout = 45000
                }

                OutputStreamWriter(connection.outputStream, "UTF-8").use { writer ->
                    writer.write(bodyStr)
                    writer.flush()
                }

                val elapsed = System.currentTimeMillis() - startMs
                val responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    val responseText = connection.inputStream.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
                    return onSuccess(responseText, elapsed)
                }

                val errorStream = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText) ?: ""
                val cleanMessage = try {
                    val errRoot = JSONObject(errorStream)
                    errRoot.optJSONObject("error")?.optString("message").orEmpty()
                        .ifBlank { errRoot.optString("message") }
                } catch (_: Exception) {
                    ""
                }.ifBlank { errorStream.ifBlank { "HTTP $responseCode" } }

                val isTransientHttp = responseCode == 429 || responseCode in 500..504
                if (isTransientHttp && attempt < maxAttempts) {
                    val retrySec = Regex("retry in ([0-9.]+)s", RegexOption.IGNORE_CASE)
                        .find(cleanMessage)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    val waitMs = if (retrySec != null) {
                        ((retrySec + 1.0) * 1000.0).toLong().coerceIn(2000L, 35000L)
                    } else {
                        1500L * attempt
                    }
                    AgentLogger.log(
                        category = LogCategory.ERROR,
                        title = "Geçici API yanıtı ($responseCode), ${waitMs / 1000} sn sonra yeniden deneniyor",
                        detail = cleanMessage,
                        durationMs = elapsed
                    )
                    onRetryStatus(
                        if (responseCode == 429) {
                            "API limiti doldu, ${waitMs / 1000} saniye bekleyip devam ediyorum…"
                        } else {
                            "Sunucu yoğun, yeniden düşünülüyor ($attempt/$maxAttempts)…"
                        }
                    )
                    delay(waitMs)
                    continue
                }

                AgentLogger.log(
                    category = LogCategory.ERROR,
                    title = "API Hatası ($responseCode)",
                    detail = cleanMessage,
                    durationMs = elapsed
                )
                return GeminiTurnResult.Error("API ($responseCode): $cleanMessage")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val elapsed = System.currentTimeMillis() - startMs
                val msg = e.localizedMessage ?: e.javaClass.simpleName
                if (attempt < maxAttempts) {
                    AgentLogger.log(
                        category = LogCategory.ERROR,
                        title = "Bağlantı gecikmesi, yeniden deneniyor ($attempt/$maxAttempts)",
                        detail = msg,
                        durationMs = elapsed
                    )
                    onRetryStatus("Bağlantı yavaşladı, yeniden düşünülüyor ($attempt/$maxAttempts)…")
                    delay(1200L * attempt)
                    continue
                }
                AgentLogger.log(
                    category = LogCategory.ERROR,
                    title = "Bağlantı Hatası",
                    detail = msg,
                    durationMs = elapsed
                )
                return GeminiTurnResult.Error("Bağlantı Hatası: $msg")
            } finally {
                try { connection?.disconnect() } catch (_: Exception) {}
            }
        }

        return GeminiTurnResult.Error("Bağlantı zaman aşımına uğradı.")
    }

    private fun parseGeminiTurn(
        responseText: String,
        session: AgentSession,
        elapsedMs: Long
    ): GeminiTurnResult {
        val root = JSONObject(responseText)
        val usage = root.optJSONObject("usageMetadata")
        val tokenSummary = if (usage != null) {
            "Token: in=${usage.optInt("promptTokenCount")}, out=${usage.optInt("candidatesTokenCount")}, total=${usage.optInt("totalTokenCount")}"
        } else ""

        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            AgentLogger.log(LogCategory.ERROR, "Boş Gemini yanıtı", responseText.take(500), elapsedMs)
            return GeminiTurnResult.Error("Model yanıt üretemedi.")
        }

        val content = candidates.getJSONObject(0).optJSONObject("content")
            ?: return GeminiTurnResult.Error("Model yanıt içeriği boş.")

        session.appendGeminiModelContent(content)

        // --- Token sayacını artır (günlük / aylık) ---
        recordTokenUsage(usage)

        val parts = content.optJSONArray("parts") ?: JSONArray()
        val toolCalls = mutableListOf<ToolCallRequest>()
        val textParts = mutableListOf<String>()

        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val fnCall = part.optJSONObject("functionCall")
            if (fnCall != null) {
                val name = fnCall.optString("name")
                val args = fnCall.optJSONObject("args") ?: JSONObject()
                if (name.isNotBlank()) {
                    toolCalls.add(ToolCallRequest(callId = "call_${i}_${System.currentTimeMillis()}", name = name, args = args))
                }
            } else if (part.has("text")) {
                val txt = part.optString("text").trim()
                if (txt.isNotEmpty() && !part.optBoolean("thought", false)) {
                    textParts.add(txt)
                }
            }
        }

        val mirroredAssistant = JSONObject().apply {
            put("role", "assistant")
            put("content", if (textParts.isNotEmpty()) textParts.joinToString("\n") else JSONObject.NULL)
            if (toolCalls.isNotEmpty()) {
                put("tool_calls", JSONArray().apply {
                    toolCalls.forEach { tc ->
                        put(JSONObject().apply {
                            put("id", tc.callId)
                            put("type", "function")
                            put("function", JSONObject().apply {
                                put("name", tc.name)
                                put("arguments", tc.args.toString())
                            })
                        })
                    }
                })
            }
        }
        session.appendOpenAiAssistantMessage(mirroredAssistant)

        return finalizeParsedTurn(toolCalls, textParts, tokenSummary, elapsedMs)
    }

    private fun parseOpenAiTurn(
        responseText: String,
        session: AgentSession,
        elapsedMs: Long
    ): GeminiTurnResult {
        val root = JSONObject(responseText)
        val usage = root.optJSONObject("usage")
        val tokenSummary = if (usage != null) {
            "Token: in=${usage.optInt("prompt_tokens")}, out=${usage.optInt("completion_tokens")}, total=${usage.optInt("total_tokens")}"
        } else ""

        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            AgentLogger.log(LogCategory.ERROR, "Boş OpenAI yanıtı", responseText.take(500), elapsedMs)
            return GeminiTurnResult.Error("Sunucu yanıt üretemedi.")
        }

        val message = choices.getJSONObject(0).optJSONObject("message")
            ?: return GeminiTurnResult.Error("Sunucu mesaj içeriği boş.")

        session.appendOpenAiAssistantMessage(message)

        // --- Token sayacını artır (günlük / aylık) ---
        recordTokenUsage(usage)

        val toolCalls = mutableListOf<ToolCallRequest>()
        val tcArray = message.optJSONArray("tool_calls")
        if (tcArray != null) {
            for (i in 0 until tcArray.length()) {
                val tc = tcArray.optJSONObject(i) ?: continue
                val callId = tc.optString("id").ifBlank { "call_$i" }
                val fn = tc.optJSONObject("function") ?: continue
                val name = fn.optString("name")
                val argsRaw = fn.optString("arguments", "{}")
                val args = try {
                    JSONObject(argsRaw)
                } catch (_: Exception) {
                    JSONObject()
                }
                if (name.isNotBlank()) {
                    toolCalls.add(ToolCallRequest(callId = callId, name = name, args = args))
                }
            }
        }

        val contentText = message.optString("content").trim()
        val textParts = if (contentText.isNotEmpty() && contentText != "null") listOf(contentText) else emptyList()

        val mirroredGemini = JSONObject().apply {
            put("role", "model")
            put("parts", JSONArray().apply {
                textParts.forEach { txt -> put(JSONObject().apply { put("text", txt) }) }
                toolCalls.forEach { tc ->
                    put(JSONObject().apply {
                        put("functionCall", JSONObject().apply {
                            put("name", tc.name)
                            put("args", tc.args)
                        })
                    })
                }
            })
        }
        session.appendGeminiModelContent(mirroredGemini)

        return finalizeParsedTurn(toolCalls, textParts, tokenSummary, elapsedMs)
    }

    private fun finalizeParsedTurn(
        toolCalls: List<ToolCallRequest>,
        textParts: List<String>,
        tokenSummary: String,
        elapsedMs: Long
    ): GeminiTurnResult {
        return when {
            toolCalls.isNotEmpty() -> {
                val callSummary = toolCalls.joinToString("\n") { "${it.name}(${it.args})" }
                AgentLogger.log(
                    category = LogCategory.LLM_RES,
                    title = "Model Araç Çağrısı (${toolCalls.size} adet)",
                    detail = "$tokenSummary\n$callSummary".trim(),
                    durationMs = elapsedMs
                )
                GeminiTurnResult.ToolCalls(toolCalls)
            }
            textParts.isNotEmpty() -> {
                val txt = textParts.joinToString("\n")
                AgentLogger.log(
                    category = LogCategory.LLM_RES,
                    title = "Model Metin Yanıtı",
                    detail = "$tokenSummary\n$txt".trim(),
                    durationMs = elapsedMs
                )
                GeminiTurnResult.TextResponse(txt)
            }
            else -> {
                AgentLogger.log(LogCategory.ERROR, "Boş tur", tokenSummary, elapsedMs)
                GeminiTurnResult.Error("Model boş bir tur döndürdü.")
            }
        }
    }

    private fun recordTokenUsage(usage: JSONObject?) {
        if (usage == null) return
        val now = java.util.Date()
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(now)
        val month = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(now)

        // Gün / ay değişmişsa sayaçları sıfırla
        val lastReset = preferences.lastTokenResetDate
        if (lastReset.isEmpty() || lastReset != today) {
            preferences.dailyTokenCount = 0
            preferences.dailyRequestCount = 0
        }
        if (lastReset.isEmpty() || lastReset.substringBefore("-") != month.substringBefore("-") ||
            lastReset.substringAfter("-").substringBefore("-") != month.substringAfter("-")) {
            preferences.monthlyTokenCount = 0
            preferences.monthlyRequestCount = 0
        }
        preferences.lastTokenResetDate = today

        val promptTokens = when {
            usage.has("promptTokenCount") -> usage.optInt("promptTokenCount", 0)
            usage.has("prompt_tokens") -> usage.optInt("prompt_tokens", 0)
            else -> 0
        }
        val completionTokens = when {
            usage.has("candidatesTokenCount") -> usage.optInt("candidatesTokenCount", 0)
            usage.has("completion_tokens") -> usage.optInt("completion_tokens", 0)
            else -> 0
        }
        val totalTokens = when {
            usage.has("totalTokenCount") -> usage.optInt("totalTokenCount", 0)
            usage.has("total_tokens") -> usage.optInt("total_tokens", 0)
            else -> promptTokens + completionTokens
        }

        preferences.dailyTokenCount += totalTokens
        preferences.monthlyTokenCount += totalTokens
        preferences.dailyRequestCount += 1
        preferences.monthlyRequestCount += 1

        if (preferences.tokenLimitWarningEnabled && isDailyTokenLimitReached()) {
            AgentLogger.log(
                category = LogCategory.ERROR,
                title = "Günlük Token Limiti Aşıldı",
                detail = "${preferences.dailyTokenCount} / ${preferences.dailyTokenLimit}"
            )
        }
    }

    fun isDailyTokenLimitReached(): Boolean {
        val limit = preferences.dailyTokenLimit
        return limit > 0L && preferences.dailyTokenCount >= limit
    }
}
