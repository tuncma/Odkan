package com.odkan.android.agent.runtime.tools

import com.odkan.android.agent.settings.AgentPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Tüm kayıtlı cihaz araçlarını yöneten ve hem Gemini hem OpenAI-uyumlu
 * (NVIDIA NIM, Ollama, LM Studio, OpenAI, OpenRouter) araç şemalarını üreten kayıt merkezi.
 */
class AgentToolRegistry {

    private val tools = linkedMapOf<String, AgentTool>()
    private var geminiPayloadCache: JSONArray? = null
    private var openAiPayloadCache: JSONArray? = null

    fun register(tool: AgentTool) {
        tools[tool.name] = tool
        geminiPayloadCache = null
        openAiPayloadCache = null
    }

    fun registerAll(vararg items: AgentTool) {
        items.forEach { register(it) }
    }

    fun get(name: String): AgentTool? = tools[name]

    fun buildGeminiToolsPayload(): JSONArray {
        geminiPayloadCache?.let { return it }
        val declarations = JSONArray()
        tools.values.forEach { tool ->
            declarations.put(tool.toFunctionDeclarationJson())
        }
        return JSONArray().apply {
            put(JSONObject().apply {
                put("functionDeclarations", declarations)
            })
        }.also { geminiPayloadCache = it }
    }

    fun buildOpenAiToolsPayload(): JSONArray {
        openAiPayloadCache?.let { return it }
        val arr = JSONArray()
        tools.values.forEach { tool ->
            arr.put(JSONObject().apply {
                put("type", "function")
                put("function", JSONObject().apply {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", normalizeJsonSchemaTypes(tool.parametersSchema))
                })
            })
        }
        return arr.also { openAiPayloadCache = it }
    }

    private fun normalizeJsonSchemaTypes(obj: JSONObject): JSONObject {
        val copy = JSONObject(obj.toString())
        if (copy.has("type")) {
            copy.put("type", copy.optString("type").lowercase(Locale.ROOT))
        }
        val props = copy.optJSONObject("properties")
        if (props != null) {
            val keys = props.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val child = props.optJSONObject(k)
                if (child != null) {
                    props.put(k, normalizeJsonSchemaTypes(child))
                }
            }
        }
        val items = copy.optJSONObject("items")
        if (items != null) {
            copy.put("items", normalizeJsonSchemaTypes(items))
        }
        return copy
    }

    suspend fun execute(
        name: String,
        args: JSONObject,
        ctx: ToolExecutionContext
    ): ToolExecutionOutcome {
        val tool = tools[name] ?: return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("error", "Unknown tool: $name")
            }
        )

        // --- Yıkıcı / riskli eylem onay kilidi ---
        val preferences = AgentPreferences(ctx.appContext)
        val riskyTools = setOf(
            "exec_shell",
            "clear_notifications",
            "make_phone_call",
            "send_sms",
            "delete_file"
        )
        val isRiskyIntent = name == "send_intent" &&
            args.optString("action", "").contains("CALL", ignoreCase = true)
        if (preferences.requireApproval && (riskyTools.contains(name) || isRiskyIntent) && ctx.approvedTools[name] != true) {
            ctx.approvedTools[name] = false
            val isTr = preferences.appLanguage == "tr"
            return ToolExecutionOutcome.AskUser(
                question = if (isTr) {
                    "Riskli işlem '${name}'ı çalıştırmak istediğinize emin misiniz?"
                } else {
                    "Are you sure you want to run the sensitive action '$name'?"
                },
                options = if (isTr) listOf("Evet", "Hayır") else listOf("Yes", "No")
            )
        }
        ctx.approvedTools.remove(name)

        return try {
            tool.execute(args, ctx)
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("error", "Tool '$name' failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
                }
            )
        }
    }
}
