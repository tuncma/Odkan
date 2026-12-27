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

    fun register(tool: AgentTool) {
        tools[tool.name] = tool
    }

    fun registerAll(vararg items: AgentTool) {
        items.forEach { register(it) }
    }

    fun get(name: String): AgentTool? = tools[name]

    fun buildGeminiToolsPayload(): JSONArray {
        val declarations = JSONArray()
        tools.values.forEach { tool ->
            declarations.put(tool.toFunctionDeclarationJson())
        }
        return JSONArray().apply {
            put(JSONObject().apply {
                put("functionDeclarations", declarations)
            })
        }
    }

    fun buildOpenAiToolsPayload(): JSONArray {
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
        return arr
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
            "make_phone_call",
            "send_sms",
            "write_text_file",
            "delete_file",
            "move_file",
            "add_calendar_event",
            "set_alarm",
            "set_timer",
            "toggle_flashlight",
            "clear_notifications"
        )
        if (preferences.requireApproval && riskyTools.contains(name) && ctx.approvedTools[name] != true) {
            ctx.approvedTools[name] = false
            return ToolExecutionOutcome.AskUser(
                question = "Riskli işlem '${name}'ı çalıştırmak istediğinize emin misiniz?",
                options = listOf("Evet", "Hayır")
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
