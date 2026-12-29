package com.odkan.android.agent.settings

import java.util.UUID

enum class LlmProviderType(
    val displayName: String,
    val defaultBaseUrl: String,
    val requiresApiKey: Boolean,
    val isUrlEditable: Boolean
) {
    GEMINI(
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        requiresApiKey = true,
        isUrlEditable = false
    ),
    NVIDIA_NIM(
        displayName = "NVIDIA NIM",
        defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
        requiresApiKey = true,
        isUrlEditable = false
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        requiresApiKey = true,
        isUrlEditable = false
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        requiresApiKey = true,
        isUrlEditable = false
    ),
    CUSTOM_LOCAL(
        displayName = "Custom Server / Local",
        defaultBaseUrl = "http://192.168.1.100:11434/v1",
        requiresApiKey = false,
        isUrlEditable = true
    );

    fun localizedDisplayName(isTr: Boolean): String = when (this) {
        CUSTOM_LOCAL -> if (isTr) "Kendi Sunucum / Local" else "Custom Server / Local"
        else -> displayName
    }
}

data class LlmProviderProfile(
    val id: String = UUID.randomUUID().toString(),
    val profileName: String,
    val providerType: LlmProviderType,
    val baseUrl: String,
    val apiKey: String,
    val modelId: String,
    val isEnabled: Boolean = true
)
