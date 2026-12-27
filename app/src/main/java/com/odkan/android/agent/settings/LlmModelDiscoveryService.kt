package com.odkan.android.agent.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

data class LlmModelOption(
    val id: String,
    val displayName: String
)

sealed class LlmModelFetchResult {
    data class Success(val models: List<LlmModelOption>) : LlmModelFetchResult()
    data class Error(val message: String) : LlmModelFetchResult()
}

object LlmModelDiscoveryService {

    suspend fun fetchModels(
        providerType: LlmProviderType,
        baseUrl: String,
        apiKey: String
    ): LlmModelFetchResult = withContext(Dispatchers.IO) {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val cleanKey = apiKey.trim()

        val isTr = AgentPreferences.appLanguageFlow.value == "tr"
        if (cleanUrl.isEmpty()) {
            return@withContext LlmModelFetchResult.Error(
                if (isTr) "Sunucu Base URL adresi boş olamaz." else "Server Base URL cannot be empty."
            )
        }
        if (providerType.requiresApiKey && cleanKey.isEmpty()) {
            return@withContext LlmModelFetchResult.Error(
                if (isTr) "${providerType.displayName} için API anahtarı gerekli." else "API key is required for ${providerType.displayName}."
            )
        }

        if (providerType == LlmProviderType.GEMINI) {
            return@withContext fetchGeminiModels(cleanUrl, cleanKey)
        }
        return@withContext fetchOpenAiCompatibleModels(cleanUrl, cleanKey)
    }

    private fun fetchGeminiModels(baseUrl: String, apiKey: String): LlmModelFetchResult {
        return try {
            val connection = (URL("$baseUrl/models?key=$apiKey").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 15000
            }

            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                val errBody = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText) ?: ""
                val msg = extractErrorMessage(errBody).ifBlank { "HTTP $code" }
                return LlmModelFetchResult.Error("Modeller alınamadı: $msg")
            }

            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
            val arr = JSONObject(body).optJSONArray("models")
                ?: return LlmModelFetchResult.Error("Model listesi boş döndü.")

            val result = mutableListOf<LlmModelOption>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("name").removePrefix("models/")
                if (!id.startsWith("gemini", ignoreCase = true)) continue
                val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGenerate = false
                for (m in 0 until methods.length()) {
                    if (methods.optString(m) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
                if (!supportsGenerate) continue
                val displayName = obj.optString("displayName").ifBlank { id }
                result.add(LlmModelOption(id = id, displayName = displayName))
            }

            if (result.isEmpty()) {
                LlmModelFetchResult.Error("Uyumlu Gemini modeli bulunamadı.")
            } else {
                LlmModelFetchResult.Success(result.sortedByDescending { it.id })
            }
        } catch (e: Exception) {
            LlmModelFetchResult.Error("Bağlantı hatası: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun fetchOpenAiCompatibleModels(baseUrl: String, apiKey: String): LlmModelFetchResult {
        return try {
            val connection = (URL("$baseUrl/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                if (apiKey.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                connectTimeout = 15000
                readTimeout = 15000
            }

            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                val errBody = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use(BufferedReader::readText) ?: ""
                val msg = extractErrorMessage(errBody).ifBlank { "HTTP $code" }
                return LlmModelFetchResult.Error("Sunucu model listesi alınamadı: $msg")
            }

            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
            val root = JSONObject(body)
            val dataArr = root.optJSONArray("data") ?: root.optJSONArray("models")
                ?: return LlmModelFetchResult.Error("Sunucudan model listesi okunamadı.")

            val result = mutableListOf<LlmModelOption>()
            for (i in 0 until dataArr.length()) {
                val obj = dataArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { obj.optString("name") }
                if (id.isNotBlank() && isChatCapableModel(id)) {
                    result.add(LlmModelOption(id = id, displayName = id))
                }
            }

            if (result.isEmpty()) {
                LlmModelFetchResult.Error("Sunucuda model bulunamadı; model adını elle yazabilirsiniz.")
            } else {
                LlmModelFetchResult.Success(result.sortedBy { it.id })
            }
        } catch (e: Exception) {
            LlmModelFetchResult.Error("Sunucuya ulaşılamadı: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun isChatCapableModel(modelId: String): Boolean {
        val lower = modelId.lowercase()
        val nonChatKeywords = listOf(
            "embed", "rerank", "retriever", "guard", "safety",
            "detector", "whisper", "tts", "dall-e", "moderation",
            "bge-", "e5-", "nvclip", "gliner", "calibration"
        )
        return nonChatKeywords.none { lower.contains(it) }
    }

    private fun extractErrorMessage(errBody: String): String {
        return try {
            val root = JSONObject(errBody)
            root.optJSONObject("error")?.optString("message").orEmpty()
                .ifBlank { root.optString("message") }
        } catch (_: Exception) {
            ""
        }
    }
}
