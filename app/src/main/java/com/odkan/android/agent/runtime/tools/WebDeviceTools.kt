package com.odkan.android.agent.runtime.tools

import android.content.Intent
import android.net.Uri
import org.json.JSONObject

/**
 * Doğrudan web / özel URL şeması açan araç.
 * Chrome'u başlatıp adres çubuğuna yazmak yerine tek adımda hedefi açar.
 */
object OpenUrlTool : AgentTool {
    override val name = "open_url"
    override val description = "Opens a URL in the default browser or an app that handles the scheme (http, https, mailto, tel, etc.)."
    override val parametersSchema = schema(
        properties = mapOf(
            "url" to prop("STRING", "The URL to open (e.g. https://example.com, mailto:someone@example.com).")
        ),
        required = listOf("url")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val url = args.getString("url").trim()
        if (url.isBlank()) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "URL is required.")
                }
            )
        }

        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.appContext.startActivity(intent)
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("url", url)
                },
                statusMessage = "Bağlantı açılıyor: $url",
                voiceMessage = "Bağlantı açılıyor"
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Failed to open URL")
                }
            )
        }
    }
}