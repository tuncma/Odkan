package com.odkan.android.agent.settings

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AgentExecutionMode {
    VIRTUAL_DISPLAY,
    PRIMARY_DISPLAY
}

class AgentPreferences(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        migrateLegacyGeminiIfNeeded()
        // İlk kurulumda dil tercihini sistem diline göre belirle (tr -> tr, diğerleri -> en)
        val storedLang = prefs.getString(KEY_APP_LANGUAGE, null)
        val resolved = if (storedLang == "tr" || storedLang == "en") storedLang else resolveDefaultLanguage()
        if (storedLang == null) {
            prefs.edit().putString(KEY_APP_LANGUAGE, resolved).apply()
        }
        _appLanguageFlow.value = resolved
        _isAgentEnabledFlow.value = prefs.getBoolean(KEY_AGENT_ENABLED, true)
    }

    var appLanguage: String
        get() {
            val stored = prefs.getString(KEY_APP_LANGUAGE, null)
            return if (stored == "tr" || stored == "en") stored else resolveDefaultLanguage()
        }
        set(value) {
            val normalized = if (value.lowercase() == "tr") "tr" else "en"
            prefs.edit().putString(KEY_APP_LANGUAGE, normalized).apply()
            _appLanguageFlow.value = normalized
        }

    var isAgentEnabled: Boolean
        get() = prefs.getBoolean(KEY_AGENT_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AGENT_ENABLED, value).apply()
            _isAgentEnabledFlow.value = value
        }

    var autoFailoverEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FAILOVER, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_FAILOVER, value).apply()

    var geminiApiKey: String
        get() = getActiveProfile()?.apiKey ?: (prefs.getString(KEY_GEMINI_API_KEY, "") ?: "")
        set(value) {
            prefs.edit().putString(KEY_GEMINI_API_KEY, value.trim()).apply()
        }

    var selectedModel: String
        get() = getActiveProfile()?.modelId ?: (prefs.getString(KEY_SELECTED_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL)
        set(value) {
            prefs.edit().putString(KEY_SELECTED_MODEL, value).apply()
        }

    var activeProfileId: String
        get() = prefs.getString(KEY_ACTIVE_PROFILE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, value).apply()

    var executionMode: AgentExecutionMode
        get() {
            val modeName = prefs.getString(KEY_EXECUTION_MODE, AgentExecutionMode.VIRTUAL_DISPLAY.name)
            return try {
                AgentExecutionMode.valueOf(modeName ?: AgentExecutionMode.VIRTUAL_DISPLAY.name)
            } catch (_: Exception) {
                AgentExecutionMode.VIRTUAL_DISPLAY
            }
        }
        set(value) = prefs.edit().putString(KEY_EXECUTION_MODE, value.name).apply()

    var requireApproval: Boolean
        get() = prefs.getBoolean(KEY_REQUIRE_APPROVAL, false)
        set(value) = prefs.edit().putBoolean(KEY_REQUIRE_APPROVAL, value).apply()

    var dailyTokenCount: Long
        get() = prefs.getLong(KEY_DAILY_TOKEN_COUNT, 0)
        set(value) = prefs.edit().putLong(KEY_DAILY_TOKEN_COUNT, value).apply()

    var monthlyTokenCount: Long
        get() = prefs.getLong(KEY_MONTHLY_TOKEN_COUNT, 0)
        set(value) = prefs.edit().putLong(KEY_MONTHLY_TOKEN_COUNT, value).apply()

    var dailyRequestCount: Int
        get() = prefs.getInt(KEY_DAILY_REQUEST_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_DAILY_REQUEST_COUNT, value).apply()

    var monthlyRequestCount: Int
        get() = prefs.getInt(KEY_MONTHLY_REQUEST_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_MONTHLY_REQUEST_COUNT, value).apply()

    var lastTokenResetDate: String
        get() = prefs.getString(KEY_LAST_TOKEN_RESET_DATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_TOKEN_RESET_DATE, value).apply()

    var dailyTokenLimit: Long
        get() = prefs.getLong(KEY_DAILY_TOKEN_LIMIT, 0L)
        set(value) = prefs.edit().putLong(KEY_DAILY_TOKEN_LIMIT, value.coerceAtLeast(0L)).apply()

    var tokenLimitWarningEnabled: Boolean
        get() = prefs.getBoolean(KEY_TOKEN_LIMIT_WARNING, true)
        set(value) = prefs.edit().putBoolean(KEY_TOKEN_LIMIT_WARNING, value).apply()

    var speakStepUpdates: Boolean
        get() = prefs.getBoolean(KEY_SPEAK_STEP_UPDATES, true)
        set(value) = prefs.edit().putBoolean(KEY_SPEAK_STEP_UPDATES, value).apply()

    var confirmBeforeRunning: Boolean
        get() = prefs.getBoolean(KEY_CONFIRM_BEFORE_RUNNING, false)
        set(value) = prefs.edit().putBoolean(KEY_CONFIRM_BEFORE_RUNNING, value).apply()

    var floatingMicEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOATING_MIC_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_FLOATING_MIC_ENABLED, value).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean(KEY_WAKE_WORD_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WAKE_WORD_ENABLED, value).apply()

    var wakeWordPhrase: String
        get() = prefs.getString(KEY_WAKE_WORD_PHRASE, "odkan") ?: "odkan"
        set(value) = prefs.edit().putString(KEY_WAKE_WORD_PHRASE, value.trim().lowercase().ifEmpty { "odkan" }).apply()

    var wakeWordGreeting: String
        get() {
            val defaultGreeting = if (appLanguage == "tr") "Buyurun, dinliyorum" else "Yes, I'm listening"
            return prefs.getString(KEY_WAKE_WORD_GREETING, defaultGreeting) ?: defaultGreeting
        }
        set(value) {
            val defaultGreeting = if (appLanguage == "tr") "Buyurun, dinliyorum" else "Yes, I'm listening"
            prefs.edit().putString(KEY_WAKE_WORD_GREETING, value.trim().ifEmpty { defaultGreeting }).apply()
        }

    var ttsVoiceName: String
        get() = prefs.getString(KEY_TTS_VOICE_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TTS_VOICE_NAME, value).apply()

    var ttsPitch: Float
        get() = prefs.getFloat(KEY_TTS_PITCH, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_TTS_PITCH, value.coerceIn(0.5f, 2.0f)).apply()

    var ttsSpeechRate: Float
        get() = prefs.getFloat(KEY_TTS_SPEECH_RATE, 1.05f)
        set(value) = prefs.edit().putFloat(KEY_TTS_SPEECH_RATE, value.coerceIn(0.5f, 2.0f)).apply()

    fun getProfiles(): List<LlmProviderProfile> {
        val raw = prefs.getString(KEY_LLM_PROFILES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<LlmProviderProfile>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val typeStr = obj.optString("providerType", LlmProviderType.GEMINI.name)
                val type = try {
                    LlmProviderType.valueOf(typeStr)
                } catch (_: Exception) {
                    LlmProviderType.CUSTOM_LOCAL
                }
                list.add(
                    LlmProviderProfile(
                        id = obj.optString("id"),
                        profileName = obj.optString("profileName"),
                        providerType = type,
                        baseUrl = obj.optString("baseUrl", type.defaultBaseUrl),
                        apiKey = obj.optString("apiKey", ""),
                        modelId = obj.optString("modelId", ""),
                        isEnabled = obj.optBoolean("isEnabled", true)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveProfiles(profiles: List<LlmProviderProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("profileName", p.profileName)
                put("providerType", p.providerType.name)
                put("baseUrl", p.baseUrl)
                put("apiKey", p.apiKey)
                put("modelId", p.modelId)
                put("isEnabled", p.isEnabled)
            })
        }
        prefs.edit().putString(KEY_LLM_PROFILES, arr.toString()).apply()
    }

    fun upsertProfile(profile: LlmProviderProfile, setActive: Boolean = true) {
        val current = getProfiles().toMutableList()
        val idx = current.indexOfFirst { it.id == profile.id }
        if (idx >= 0) {
            current[idx] = profile
        } else {
            current.add(profile)
        }
        saveProfiles(current)
        if (setActive || activeProfileId.isBlank()) {
            activeProfileId = profile.id
        }
    }

    fun deleteProfile(id: String) {
        val remaining = getProfiles().filterNot { it.id == id }
        saveProfiles(remaining)
        if (activeProfileId == id) {
            activeProfileId = remaining.firstOrNull()?.id ?: ""
        }
    }

    fun getActiveProfile(): LlmProviderProfile? {
        return getOrderedActiveProfiles().firstOrNull()
    }

    fun getOrderedActiveProfiles(): List<LlmProviderProfile> {
        val profiles = getProfiles().filter {
            it.isEnabled &&
                it.baseUrl.isNotBlank() &&
                it.modelId.isNotBlank() &&
                (!it.providerType.requiresApiKey || it.apiKey.isNotBlank())
        }
        if (profiles.isEmpty()) return emptyList()
        val master = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
        return listOf(master) + profiles.filter { it.id != master.id }
    }

    fun moveProfile(id: String, delta: Int) {
        val list = getProfiles().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return
        val item = list.removeAt(idx)
        list.add(target, item)
        saveProfiles(list)
        // İlk sıradaki aktif profil her zaman Master olur
        val firstEnabled = list.firstOrNull { it.isEnabled }
        if (firstEnabled != null) {
            activeProfileId = firstEnabled.id
        }
    }

    fun toggleProfileEnabled(id: String, enabled: Boolean) {
        val list = getProfiles().map {
            if (it.id == id) it.copy(isEnabled = enabled) else it
        }
        saveProfiles(list)
        val currentMaster = list.firstOrNull { it.id == activeProfileId && it.isEnabled }
        if (currentMaster == null) {
            activeProfileId = list.firstOrNull { it.isEnabled }?.id ?: ""
        }
    }

    fun exportSettingsJson(): String {
        val root = JSONObject().apply {
            put("version", 1)
            put("appLanguage", appLanguage)
            put("isAgentEnabled", isAgentEnabled)
            put("floatingMicEnabled", floatingMicEnabled)
            put("wakeWordEnabled", wakeWordEnabled)
            put("executionMode", executionMode.name)
            put("autoFailoverEnabled", autoFailoverEnabled)
            put("requireApproval", requireApproval)
            put("dailyTokenCount", dailyTokenCount)
            put("monthlyTokenCount", monthlyTokenCount)
            put("dailyRequestCount", dailyRequestCount)
            put("monthlyRequestCount", monthlyRequestCount)
            put("lastTokenResetDate", lastTokenResetDate)
            put("dailyTokenLimit", dailyTokenLimit)
            put("tokenLimitWarningEnabled", tokenLimitWarningEnabled)
            put("speakStepUpdates", speakStepUpdates)
            put("confirmBeforeRunning", confirmBeforeRunning)
            put("activeProfileId", activeProfileId)
            put("wakeWordPhrase", wakeWordPhrase)
            put("wakeWordGreeting", wakeWordGreeting)
            put("ttsVoiceName", ttsVoiceName)
            put("ttsPitch", ttsPitch.toDouble())
            put("ttsSpeechRate", ttsSpeechRate.toDouble())
            put("profilesRaw", prefs.getString(KEY_LLM_PROFILES, "[]") ?: "[]")
        }
        return root.toString(2)
    }

    fun importSettingsJson(jsonText: String): Boolean {
        return try {
            val root = JSONObject(jsonText)
            if (root.has("profilesRaw")) {
                val profilesRaw = root.optString("profilesRaw", "[]")
                JSONArray(profilesRaw)
                prefs.edit().putString(KEY_LLM_PROFILES, profilesRaw).apply()
            }

            if (root.has("appLanguage")) appLanguage = root.optString("appLanguage", appLanguage)
            if (root.has("isAgentEnabled")) isAgentEnabled = root.optBoolean("isAgentEnabled", true)
            if (root.has("floatingMicEnabled")) floatingMicEnabled = root.optBoolean("floatingMicEnabled", false)
            if (root.has("wakeWordEnabled")) wakeWordEnabled = root.optBoolean("wakeWordEnabled", false)
            if (root.has("executionMode")) {
                try {
                    executionMode = AgentExecutionMode.valueOf(root.optString("executionMode"))
                } catch (_: Exception) {}
            }
            if (root.has("autoFailoverEnabled")) autoFailoverEnabled = root.optBoolean("autoFailoverEnabled", true)
            if (root.has("requireApproval")) requireApproval = root.optBoolean("requireApproval", false)
            if (root.has("dailyTokenCount")) dailyTokenCount = root.optLong("dailyTokenCount", 0)
            if (root.has("monthlyTokenCount")) monthlyTokenCount = root.optLong("monthlyTokenCount", 0)
            if (root.has("dailyRequestCount")) dailyRequestCount = root.optInt("dailyRequestCount", 0)
            if (root.has("monthlyRequestCount")) monthlyRequestCount = root.optInt("monthlyRequestCount", 0)
            if (root.has("lastTokenResetDate")) lastTokenResetDate = root.optString("lastTokenResetDate", "")
            if (root.has("dailyTokenLimit")) dailyTokenLimit = root.optLong("dailyTokenLimit", 0L)
            if (root.has("tokenLimitWarningEnabled")) tokenLimitWarningEnabled = root.optBoolean("tokenLimitWarningEnabled", true)
            if (root.has("speakStepUpdates")) speakStepUpdates = root.optBoolean("speakStepUpdates", true)
            if (root.has("confirmBeforeRunning")) confirmBeforeRunning = root.optBoolean("confirmBeforeRunning", false)
            if (root.has("activeProfileId")) activeProfileId = root.optString("activeProfileId", "")
            if (root.has("wakeWordPhrase")) wakeWordPhrase = root.optString("wakeWordPhrase", wakeWordPhrase)
            if (root.has("wakeWordGreeting")) wakeWordGreeting = root.optString("wakeWordGreeting", wakeWordGreeting)
            if (root.has("ttsVoiceName")) ttsVoiceName = root.optString("ttsVoiceName", "")
            if (root.has("ttsPitch")) {
                val p = root.optDouble("ttsPitch", 1.0).toFloat()
                if (!p.isNaN()) ttsPitch = p
            }
            if (root.has("ttsSpeechRate")) {
                val r = root.optDouble("ttsSpeechRate", 1.05).toFloat()
                if (!r.isNaN()) ttsSpeechRate = r
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun migrateLegacyGeminiIfNeeded() {
        val existing = prefs.getString(KEY_LLM_PROFILES, "") ?: ""
        if (existing.isNotBlank()) return
        val legacyKey = (prefs.getString(KEY_GEMINI_API_KEY, "") ?: "").trim()
        val legacyModel = (prefs.getString(KEY_SELECTED_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL).trim()
        if (legacyKey.isNotEmpty()) {
            val migrated = LlmProviderProfile(
                profileName = "Google Gemini",
                providerType = LlmProviderType.GEMINI,
                baseUrl = LlmProviderType.GEMINI.defaultBaseUrl,
                apiKey = legacyKey,
                modelId = legacyModel.ifBlank { DEFAULT_MODEL }
            )
            saveProfiles(listOf(migrated))
            activeProfileId = migrated.id
        }
    }

    companion object {
        private const val PREFS_NAME = "odkan_agent_preferences"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_SELECTED_MODEL = "selected_model"
        private const val KEY_LLM_PROFILES = "llm_profiles_json"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val KEY_EXECUTION_MODE = "execution_mode"
        private const val KEY_FLOATING_MIC_ENABLED = "floating_mic_enabled"
        private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
        private const val KEY_WAKE_WORD_PHRASE = "wake_word_phrase"
        private const val KEY_WAKE_WORD_GREETING = "wake_word_greeting"
        private const val KEY_TTS_VOICE_NAME = "tts_voice_name"
        private const val KEY_TTS_PITCH = "tts_pitch"
        private const val KEY_TTS_SPEECH_RATE = "tts_speech_rate"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_AGENT_ENABLED = "agent_enabled"
        private const val KEY_AUTO_FAILOVER = "auto_failover_enabled"
        private const val KEY_REQUIRE_APPROVAL = "require_approval"
        private const val KEY_DAILY_TOKEN_COUNT = "daily_token_count"
        private const val KEY_MONTHLY_TOKEN_COUNT = "monthly_token_count"
        private const val KEY_DAILY_REQUEST_COUNT = "daily_request_count"
        private const val KEY_MONTHLY_REQUEST_COUNT = "monthly_request_count"
        private const val KEY_LAST_TOKEN_RESET_DATE = "last_token_reset_date"
        private const val KEY_DAILY_TOKEN_LIMIT = "daily_token_limit"
        private const val KEY_TOKEN_LIMIT_WARNING = "token_limit_warning"
        private const val KEY_SPEAK_STEP_UPDATES = "speak_step_updates"
        private const val KEY_CONFIRM_BEFORE_RUNNING = "confirm_before_running"

        const val DEFAULT_MODEL = "gemini-2.5-flash"

        private val _appLanguageFlow = MutableStateFlow(resolveDefaultLanguage())
        val appLanguageFlow: StateFlow<String> = _appLanguageFlow.asStateFlow()

        private val _isAgentEnabledFlow = MutableStateFlow(true)
        val isAgentEnabledFlow: StateFlow<Boolean> = _isAgentEnabledFlow.asStateFlow()

        fun resolveDefaultLanguage(): String {
            return if (Locale.getDefault().language.lowercase() == "tr") "tr" else "en"
        }

        fun localizedContext(base: Context, lang: String = _appLanguageFlow.value): Context {
            val locale = Locale(lang)
            val config = Configuration(base.resources.configuration).apply {
                setLocale(locale)
                setLayoutDirection(locale)
            }
            return base.createConfigurationContext(config)
        }
    }
}
