package com.odkan.android.agent.runtime.tools

import android.content.Context
import com.odkan.android.agent.runtime.display.SandboxedVirtualDisplayManager
import com.odkan.android.agent.runtime.input.AiAccessibilityService
import com.odkan.android.agent.runtime.input.DualLayerInputEngine
import com.odkan.android.agent.runtime.memory.UserMemoryDao
import com.odkan.android.agent.runtime.privileged.UniversalExecutionManager
import com.odkan.android.agent.settings.AgentExecutionMode
import org.json.JSONObject

/**
 * Cihaz üzerindeki tüm araçların ortak çalışma bağlamı.
 */
data class ToolExecutionContext(
    val appContext: Context,
    val accessibilityService: AiAccessibilityService,
    val inputEngine: DualLayerInputEngine,
    val virtualDisplayManager: SandboxedVirtualDisplayManager,
    val userMemoryDao: UserMemoryDao,
    val executionMode: AgentExecutionMode,
    val targetDisplayId: Int,
    val captureDom: Boolean = true,
    val onAppLaunched: (String) -> Unit,
    val executionManager: UniversalExecutionManager? = null,
    var approvedTools: MutableMap<String, Boolean> = mutableMapOf()
)

/**
 * Bir aracın çalışma sonucu.
 */
sealed class ToolExecutionOutcome {
    data class Continue(
        val responsePayload: JSONObject,
        val isEphemeralScreenData: Boolean = false,
        val statusMessage: String? = null,
        val voiceMessage: String? = null,
        val imageBase64: String? = null
    ) : ToolExecutionOutcome()

    data class AskUser(
        val question: String,
        val options: List<String> = emptyList()
    ) : ToolExecutionOutcome()

    data class Finish(
        val summary: String,
        val succeeded: Boolean = true,
        val evidence: String = ""
    ) : ToolExecutionOutcome()
}

/**
 * Genişletilebilir evrensel cihaz aracı arayüzü.
 * Yeni yetenekler (ör. Kişiler, Takvim, Kamera/Vision) ana motoru değiştirmeden bu arayüzle eklenir.
 */
interface AgentTool {
    val name: String
    val description: String
    val parametersSchema: JSONObject

    fun toFunctionDeclarationJson(): JSONObject {
        return JSONObject().apply {
            put("name", name)
            put("description", description)
            put("parameters", parametersSchema)
        }
    }

    suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome
}
