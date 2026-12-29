package com.odkan.android.agent.engine

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.view.Display
import com.odkan.android.agent.designsystem.AgentTelemetryState
import com.odkan.android.agent.designsystem.HapticTelemetryEngine
import com.odkan.android.agent.runtime.audio.AudioIsolationManager
import com.odkan.android.agent.runtime.audio.VoiceInteractionManager
import com.odkan.android.agent.runtime.audio.WakeWordService
import com.odkan.android.agent.runtime.display.SandboxedVirtualDisplayManager
import com.odkan.android.agent.runtime.input.AiAccessibilityService
import com.odkan.android.agent.runtime.input.DualLayerInputEngine
import com.odkan.android.agent.runtime.memory.AgentDatabase
import com.odkan.android.agent.runtime.memory.ScheduledTaskWorker
import com.odkan.android.agent.runtime.privileged.UniversalExecutionManager
import com.odkan.android.agent.runtime.tools.AgentToolRegistry
import com.odkan.android.agent.runtime.tools.AskUserTool
import com.odkan.android.agent.runtime.tools.CaptureScreenTool
import com.odkan.android.agent.runtime.tools.ClearNotificationsTool
import com.odkan.android.agent.runtime.tools.ClickNodeTool
import com.odkan.android.agent.runtime.tools.ExecShellTool
import com.odkan.android.agent.runtime.tools.FetchWebTool
import com.odkan.android.agent.runtime.tools.FinishTaskTool
import com.odkan.android.agent.runtime.tools.GetDeviceContextTool
import com.odkan.android.agent.runtime.tools.GetLocationTool
import com.odkan.android.agent.runtime.tools.LaunchAppTool
import com.odkan.android.agent.runtime.tools.ListInstalledAppsTool
import com.odkan.android.agent.runtime.tools.PressKeyTool
import com.odkan.android.agent.runtime.tools.QueryContentTool
import com.odkan.android.agent.runtime.tools.ReadNotificationsTool
import com.odkan.android.agent.runtime.tools.ReadScreenDomTool
import com.odkan.android.agent.runtime.tools.RecallTool
import com.odkan.android.agent.runtime.tools.RememberTool
import com.odkan.android.agent.runtime.tools.ScrollScreenTool
import com.odkan.android.agent.runtime.tools.SendIntentTool
import com.odkan.android.agent.runtime.tools.TapCoordsTool
import com.odkan.android.agent.runtime.tools.ToolExecutionContext
import com.odkan.android.agent.runtime.tools.ToolExecutionOutcome
import com.odkan.android.agent.runtime.tools.TouchGestureTool
import com.odkan.android.agent.runtime.tools.TypeTextTool
import com.odkan.android.agent.runtime.tools.WaitTool
import com.odkan.android.agent.settings.AgentExecutionMode
import com.odkan.android.agent.settings.AgentPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

data class PendingUserQuestion(
    val question: String,
    val options: List<String> = emptyList()
)

data class CompletionPopupState(
    val title: String = "Your Request Has Been Completed",
    val summary: String,
    val succeeded: Boolean = true,
    val timestamp: Long = System.currentTimeMillis()
)

data class OrchestratorTelemetry(
    val state: AgentTelemetryState,
    val currentPackage: String = "",
    val lastAction: String = "",
    val l1CacheHits: Int = 0,
    val l2LlmCalls: Int = 0,
    val activeDisplayId: Int = -1,
    val pendingQuestion: PendingUserQuestion? = null,
    val completionPopup: CompletionPopupState? = null
)

class UniversalAgentOrchestrator(
    private val context: Context,
    private val executionManager: UniversalExecutionManager = UniversalExecutionManager()
) {
    val preferences = AgentPreferences(context)
    val virtualDisplayManager = SandboxedVirtualDisplayManager(context, executionManager)
    val audioIsolationManager = AudioIsolationManager(context, executionManager)
    val voiceManager = VoiceInteractionManager(context)
    val hapticEngine = HapticTelemetryEngine(context)

    private val database = AgentDatabase.getInstance(context)
    private val userMemoryDao = database.userMemoryDao()

    val toolRegistry = AgentToolRegistry().apply {
        registerAll(
            // Göz & Uygulama Başlatma
            ReadScreenDomTool,
            CaptureScreenTool,
            ListInstalledAppsTool,
            LaunchAppTool,
            // El & Fiziksel Etkileşim
            ClickNodeTool,
            TapCoordsTool,
            TypeTextTool,
            ScrollScreenTool,
            PressKeyTool,
            WaitTool,
            TouchGestureTool,
            // Evrensel Sistem & İşletim Sistemi Primitifleri
            SendIntentTool,
            QueryContentTool,
            ExecShellTool,
            FetchWebTool,
            GetDeviceContextTool,
            GetLocationTool,
            // Bildirim, Hafıza & Kullanıcı Etkileşimi
            ReadNotificationsTool,
            ClearNotificationsTool,
            RecallTool,
            RememberTool,
            AskUserTool,
            FinishTaskTool
        )
    }

    val brain = GeminiAgentBrain(preferences, toolRegistry)

    private val _telemetry = MutableStateFlow(
        OrchestratorTelemetry(state = AgentTelemetryState.STANDBY)
    )
    val telemetry: StateFlow<OrchestratorTelemetry> = _telemetry.asStateFlow()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingAnswerDeferred: CompletableDeferred<String>? = null
    @Volatile
    private var activeGoalJob: Job? = null
    @Volatile
    private var isCancelled: Boolean = false

    fun isRunning(): Boolean = activeGoalJob?.isActive == true

    fun initialize(mode: AgentExecutionMode = AgentExecutionMode.VIRTUAL_DISPLAY) {
        // Zamanlanmış görevler için WorkManager'ı tetikle
        ScheduledTaskWorker.enqueue(context)

        val displayId = if (mode == AgentExecutionMode.PRIMARY_DISPLAY) {
            Display.DEFAULT_DISPLAY
        } else {
            virtualDisplayManager.initialize()
        }

        _telemetry.value = _telemetry.value.copy(
            activeDisplayId = displayId,
            state = AgentTelemetryState.STANDBY
        )
    }

    fun dismissCompletionPopup() {
        _telemetry.value = _telemetry.value.copy(completionPopup = null)
    }

    private fun bringAppToFront() {
        try {
            val intent = Intent(context, com.odkan.android.agent.ui.MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    fun submitUserAnswer(answer: String) {
        val trimmed = answer.trim()
        if (trimmed.isEmpty()) return
        val isTr = preferences.appLanguage == "tr"
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.REASONING,
            pendingQuestion = null,
            lastAction = if (isTr) "Yanıtınız iletildi: $trimmed" else "Answer submitted: $trimmed"
        )
        pendingAnswerDeferred?.complete(trimmed)
        pendingAnswerDeferred = null
    }

    /**
     * Gerçek Gemini Oturumu (Brain <-> Device Agent) Döngüsü.
     * Sabit kural veya yedek mod yoktur; karar tamamen Gemini'de, uygulama Odkan'dadır.
     */
    suspend fun executeAutonomousGoal(
        userGoal: String,
        mode: AgentExecutionMode = preferences.executionMode,
        bringToFrontOnFinish: Boolean = true
    ): Boolean = coroutineScope {
        isCancelled = false
        activeGoalJob = coroutineContext[Job]

        val isTr = preferences.appLanguage == "tr"
        if (!preferences.isAgentEnabled) {
            _telemetry.value = _telemetry.value.copy(
                state = AgentTelemetryState.STANDBY,
                lastAction = if (isTr) "Odkan şu anda devre dışı." else "Odkan is currently disabled."
            )
            return@coroutineScope false
        }

        if (!brain.hasConfiguredProfile()) {
            _telemetry.value = _telemetry.value.copy(
                state = AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED,
                lastAction = if (isTr) "Aktif bir yapay zeka profili seçili değil. Ayarlar sekmesinden sağlayıcı ekleyin." else "No active AI provider profile selected. Add one in Settings."
            )
            return@coroutineScope false
        }

        if (preferences.tokenLimitWarningEnabled && brain.isDailyTokenLimitReached()) {
            val warnMsg = if (isTr) {
                "Uyarı: Günlük token limiti (${preferences.dailyTokenLimit}) aşıldı."
            } else {
                "Warning: Daily token limit (${preferences.dailyTokenLimit}) reached."
            }
            AgentLogger.log(LogCategory.ERROR, "Token Limiti Uyarısı", warnMsg)
            voiceManager.speak(warnMsg)
        }

        val a11y = AiAccessibilityService.instance
        if (a11y == null) {
            _telemetry.value = _telemetry.value.copy(
                state = AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED,
                lastAction = if (isTr) "Erişilebilirlik izni aktif değil." else "Accessibility permission is not active."
            )
            return@coroutineScope false
        }

        val targetDisplayId = if (mode == AgentExecutionMode.PRIMARY_DISPLAY) {
            Display.DEFAULT_DISPLAY
        } else {
            if (virtualDisplayManager.displayId == -1) {
                virtualDisplayManager.initialize()
            }
            virtualDisplayManager.displayId
        }

        val engine = DualLayerInputEngine(a11y, executionManager, targetDisplayId)
        val loopGuard = LoopGuard(engine, executionManager, targetDisplayId)
        val toolContext = ToolExecutionContext(
            appContext = context,
            accessibilityService = a11y,
            inputEngine = engine,
            virtualDisplayManager = virtualDisplayManager,
            userMemoryDao = userMemoryDao,
            executionMode = mode,
            targetDisplayId = targetDisplayId,
            executionManager = executionManager,
            onAppLaunched = { pkg ->
                if (mode == AgentExecutionMode.VIRTUAL_DISPLAY) {
                    audioIsolationManager.isolatePackageAudio(pkg)
                }
                _telemetry.value = _telemetry.value.copy(currentPackage = pkg)
            }
        )

        val deviceLocale = java.util.Locale.getDefault()
        val nowStr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm (EEEE)", if (isTr) java.util.Locale("tr") else java.util.Locale.US).format(java.util.Date())
        val langName = if (isTr) "Turkish (Türkçe)" else "English"
        val deviceLangLabel = "${deviceLocale.displayLanguage} (${deviceLocale.language})"
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val lockState = if (km?.isKeyguardLocked == true) "LOCKED" else "UNLOCKED"
        val shizukuState = if (executionManager.isPrivilegedAvailable()) "active" else "inactive"
        val initialPrompt = """
            User Request: "$userGoal"
            Reply Language: $langName
            Device System UI Language: $deviceLangLabel
            Device Lock State: $lockState
            Shizuku Shell: $shizukuState
            Local Time: $nowStr
        """.trimIndent()

        AgentLogger.log(
            category = LogCategory.SESSION,
            title = if (isTr) "Yeni oturum başlatıldı" else "New session started",
            detail = if (isTr) "Hedef: \"$userGoal\" | Mod: $mode" else "Goal: \"$userGoal\" | Mode: $mode"
        )

        val session = AgentSession(initialPrompt)
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.REASONING,
            activeDisplayId = targetDisplayId,
            currentPackage = "",
            pendingQuestion = null,
            completionPopup = null,
            lastAction = if (isTr) "Oturum başlatıldı: \"$userGoal\"" else "Session started: \"$userGoal\""
        )

        val maxTurns = 25
        var turn = 0
        var usedUiActions = false
        var lastObservedDomPkg = ""
        var lastObservedDomCount = -1
        var lastObservedDomText = ""
        var lastToolFailed = false
        var lastToolWasScreenshot = false
        var hasRejectedPrematureFinish = false

        while (turn < maxTurns && !isCancelled) {
            turn++

            _telemetry.value = _telemetry.value.copy(
                state = AgentTelemetryState.REASONING,
                l2LlmCalls = _telemetry.value.l2LlmCalls + 1
            )

            val result = brain.stepSession(session) { retryMessage ->
                _telemetry.value = _telemetry.value.copy(
                    state = AgentTelemetryState.REASONING,
                    lastAction = retryMessage
                )
                if (preferences.speakStepUpdates) {
                    voiceManager.speak(retryMessage, flush = true)
                }
            }
            when (result) {
                is GeminiTurnResult.Error -> {
                    voiceManager.speak(result.message)
                    _telemetry.value = _telemetry.value.copy(
                        state = AgentTelemetryState.ERROR_SELF_HEALING,
                        lastAction = result.message,
                        pendingQuestion = null
                    )
                    return@coroutineScope false
                }

                is GeminiTurnResult.TextResponse -> {
                    hapticEngine.playHeuristicHit()
                    AgentLogger.log(
                        LogCategory.SESSION,
                        if (isTr) "Oturum tamamlandı (Metin)" else "Session completed (Text)",
                        result.text
                    )
                    handleTaskFinished(result.text, true, a11y, bringToFrontOnFinish)
                    return@coroutineScope true
                }

                is GeminiTurnResult.ToolCalls -> {
                    val toolResponses = mutableListOf<SessionToolResponseItem>()

                    for ((callIndex, call) in result.calls.withIndex()) {
                        if (isCancelled) return@coroutineScope false

                        val isLastCall = callIndex == result.calls.lastIndex
                        val callCtx = toolContext.copy(captureDom = isLastCall)
                        val toolStart = System.currentTimeMillis()
                        _telemetry.value = _telemetry.value.copy(state = AgentTelemetryState.VIRTUAL_DISPLAY_ACTIVE)
                        when (val outcome = toolRegistry.execute(call.name, call.args, callCtx)) {
                            is ToolExecutionOutcome.Continue -> {
                                val toolElapsed = System.currentTimeMillis() - toolStart
                                if (call.name in setOf(
                                        "click_node", "type_text", "tap_coords", "swipe_coords",
                                        "scroll_screen", "long_press", "press_key",
                                        "send_intent", "launch_app", "open_system_settings"
                                    )
                                ) {
                                    usedUiActions = true
                                }
                                lastToolWasScreenshot = (call.name == "capture_screen" && outcome.imageBase64 != null)
                                lastToolFailed =
                                    (outcome.responsePayload.has("clicked") && !outcome.responsePayload.optBoolean("clicked", true)) ||
                                    (outcome.responsePayload.has("typed") && !outcome.responsePayload.optBoolean("typed", true)) ||
                                    (outcome.responsePayload.has("success") && !outcome.responsePayload.optBoolean("success", true))

                                var domObj = outcome.responsePayload.optJSONObject("screen_dom")
                                var domCount = domObj?.optInt("count", -1)
                                var screenPkg = domObj?.optString("pkg").orEmpty()
                                if (screenPkg.isNotBlank()) {
                                    _telemetry.value = _telemetry.value.copy(currentPackage = screenPkg)
                                }
                                if (domObj != null) {
                                    lastObservedDomPkg = screenPkg
                                    lastObservedDomCount = domCount ?: -1
                                    lastObservedDomText = domObj.optString("dom").orEmpty()
                                }
                                if (domObj != null && domCount != null && domCount > 0) {
                                    val uiHash = "${domObj.optString("pkg")}:${domObj.optString("dom").hashCode()}"
                                    when (loopGuard.evaluateState(uiHash)) {
                                        LoopGuardStatus.STUCK_DETECTED -> {
                                            AgentLogger.log(
                                                LogCategory.ERROR,
                                                if (isTr) "Döngü tespit edildi, kurtarma deneniyor" else "Loop detected, attempting recovery",
                                                uiHash
                                            )
                                            loopGuard.attemptSelfHealing(domObj.optString("pkg"))
                                            val healedDom = com.odkan.android.agent.runtime.tools.captureSettledScreenDom(
                                                callCtx,
                                                initialDelayMs = 250L,
                                                maxExtraWaitMs = 900L
                                            )
                                            outcome.responsePayload.put("screen_dom", healedDom)
                                            outcome.responsePayload.put("loop_guard_recovery", "Screen stayed unchanged; Back/tap recovery ran. Check updated screen_dom.")
                                            domObj = healedDom
                                            domCount = healedDom.optInt("count", -1)
                                            screenPkg = healedDom.optString("pkg").orEmpty()
                                            if (screenPkg.isNotBlank()) {
                                                _telemetry.value = _telemetry.value.copy(currentPackage = screenPkg)
                                            }
                                        }
                                        LoopGuardStatus.CIRCUIT_BREAKER_TRIPPED -> {
                                            val stopMsg = if (isTr) "Aynı ekranda takılı kalındı, işlem durduruldu." else "Stuck on the same screen, stopped."
                                            AgentLogger.log(
                                                LogCategory.ERROR,
                                                if (isTr) "Döngü kesici (Circuit Breaker) tetiklendi" else "Circuit breaker triggered",
                                                uiHash
                                            )
                                            voiceManager.speak(stopMsg)
                                            _telemetry.value = _telemetry.value.copy(
                                                state = AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED,
                                                lastAction = stopMsg
                                            )
                                            WakeWordService.resumeAfterExternalMic()
                                            return@coroutineScope false
                                        }
                                        LoopGuardStatus.HEALTHY -> {}
                                    }
                                }
                                val logDetail = buildString {
                                    append("Args: ${call.args}")
                                    if (outcome.responsePayload.has("clicked") && !outcome.responsePayload.optBoolean("clicked", true)) {
                                        append(" | clicked=false")
                                    }
                                    if (outcome.responsePayload.has("typed") && !outcome.responsePayload.optBoolean("typed", true)) {
                                        append(" | typed=false")
                                    }
                                    if (domCount != null && domCount >= 0) {
                                        val pkg = domObj?.optString("pkg").orEmpty()
                                        append(if (isTr) " | Ekran: $pkg ($domCount öğe)" else " | Screen: $pkg ($domCount items)")
                                        val domText = domObj?.optString("dom").orEmpty().trim()
                                        if (domText.isNotEmpty()) {
                                            append("\nDOM:\n").append(domText.take(3000))
                                        }
                                    } else if (call.name == "list_installed_apps") {
                                        val matched = outcome.responsePayload.optJSONArray("apps")
                                        if (matched != null) {
                                            append(if (isTr) " | Eşleşen: ${matched.length()}" else " | Matched: ${matched.length()}")
                                            val preview = buildString {
                                                for (i in 0 until minOf(matched.length(), 15)) {
                                                    val item = matched.optJSONObject(i) ?: continue
                                                    if (isNotEmpty()) append(", ")
                                                    append(item.optString("name")).append("=").append(item.optString("package"))
                                                }
                                            }
                                            if (preview.isNotEmpty()) append("\n$preview")
                                        }
                                    }
                                    if (outcome.responsePayload.has("error")) {
                                        append(if (isTr) " | Hata: ${outcome.responsePayload.optString("error")}" else " | Error: ${outcome.responsePayload.optString("error")}")
                                    }
                                }
                                AgentLogger.log(
                                    category = LogCategory.TOOL,
                                    title = if (isTr) "Araç: ${call.name}" else "Tool: ${call.name}",
                                    detail = logDetail,
                                    durationMs = toolElapsed
                                )
                                outcome.statusMessage?.let { msg ->
                                    _telemetry.value = _telemetry.value.copy(lastAction = msg)
                                }
                                if (preferences.speakStepUpdates) {
                                    outcome.voiceMessage?.let { vMsg ->
                                        voiceManager.speak(vMsg)
                                    }
                                }
                                toolResponses.add(
                                    SessionToolResponseItem(
                                        callId = call.callId,
                                        toolName = call.name,
                                        payload = outcome.responsePayload,
                                        isEphemeralScreenData = outcome.isEphemeralScreenData,
                                        imageBase64 = outcome.imageBase64
                                    )
                                )
                            }

                            is ToolExecutionOutcome.AskUser -> {
                                AgentLogger.log(
                                    category = LogCategory.SESSION,
                                    title = if (isTr) "Kullanıcıya soruldu" else "Asked user",
                                    detail = outcome.question
                                )
                                hapticEngine.playCircuitBreaker()
                                val deferred = CompletableDeferred<String>()
                                pendingAnswerDeferred = deferred

                                _telemetry.value = _telemetry.value.copy(
                                    state = AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED,
                                    lastAction = outcome.question,
                                    pendingQuestion = PendingUserQuestion(
                                        question = outcome.question,
                                        options = outcome.options
                                    )
                                )

                                // Cihaz kilitliyse ve soru kilit açma ile ilgiliyse kilit açıldığı anda otomatik devam et
                                val kmAsk = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                                val isUnlockQuestion = outcome.question.contains("kilit", ignoreCase = true) ||
                                    outcome.question.contains("unlock", ignoreCase = true)
                                val unlockReceiver = if (isUnlockQuestion && kmAsk?.isKeyguardLocked == true) {
                                    object : BroadcastReceiver() {
                                        override fun onReceive(ctx: Context?, intent: Intent?) {
                                            if (intent?.action == Intent.ACTION_USER_PRESENT && deferred.isActive) {
                                                submitUserAnswer("Device unlocked")
                                            }
                                        }
                                    }.also { r ->
                                        ContextCompat.registerReceiver(
                                            context,
                                            r,
                                            IntentFilter(Intent.ACTION_USER_PRESENT),
                                            ContextCompat.RECEIVER_NOT_EXPORTED
                                        )
                                        if (kmAsk.isKeyguardLocked == false && deferred.isActive) {
                                            submitUserAnswer("Device unlocked")
                                        }
                                    }
                                } else null

                                // Soruyu sesli oku, biter bitmez arka planda cevabı dinle
                                val askJob = ioScope.launch {
                                    voiceManager.speakAndWait(outcome.question)
                                    val spokenAnswer = WakeWordService.captureBackgroundAnswer(timeoutMs = 10000L)
                                    if (!spokenAnswer.isNullOrBlank() && deferred.isActive) {
                                        submitUserAnswer(spokenAnswer)
                                    }
                                }

                                val userAnswer = try {
                                    deferred.await()
                                } catch (e: Exception) {
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    return@coroutineScope false
                                } finally {
                                    askJob.cancel()
                                    unlockReceiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) {} }
                                }

                                AgentLogger.log(
                                    category = LogCategory.SESSION,
                                    title = if (isTr) "Kullanıcı yanıtı alındı" else "User answer received",
                                    detail = userAnswer
                                )
                                // Onay kilidi: kullanıcı "Evet" / onay verdiyse aracı hemen çalıştır
                                val affirmative = listOf("evet", "tamam", "onay", "olur", "ok", "yes", "sure", "do it", "yap", "onaylıyorum")
                                val isApprovalFlow = call.name != "ask_user" && toolContext.approvedTools.containsKey(call.name)
                                if (isApprovalFlow) {
                                    if (affirmative.any { userAnswer.lowercase().contains(it) }) {
                                        toolContext.approvedTools[call.name] = true
                                        when (val approvedOutcome = toolRegistry.execute(call.name, call.args, toolContext)) {
                                            is ToolExecutionOutcome.Continue -> {
                                                if (preferences.speakStepUpdates) {
                                                    approvedOutcome.voiceMessage?.let { vMsg -> voiceManager.speak(vMsg) }
                                                }
                                                toolResponses.add(
                                                    SessionToolResponseItem(
                                                        callId = call.callId,
                                                        toolName = call.name,
                                                        payload = approvedOutcome.responsePayload,
                                                        isEphemeralScreenData = approvedOutcome.isEphemeralScreenData,
                                                        imageBase64 = approvedOutcome.imageBase64
                                                    )
                                                )
                                            }
                                            is ToolExecutionOutcome.Finish -> {
                                                AgentLogger.log(
                                                    LogCategory.SESSION,
                                                    if (isTr) "Görev tamamlandı" else "Task completed",
                                                    approvedOutcome.summary
                                                )
                                                hapticEngine.playHeuristicHit()
                                                handleTaskFinished(approvedOutcome.summary, approvedOutcome.succeeded, a11y, bringToFrontOnFinish)
                                                return@coroutineScope true
                                            }
                                            is ToolExecutionOutcome.AskUser -> {
                                                toolResponses.add(
                                                    SessionToolResponseItem(
                                                        callId = call.callId,
                                                        toolName = call.name,
                                                        payload = JSONObject().apply { put("user_answer", userAnswer) },
                                                        isEphemeralScreenData = false
                                                    )
                                                )
                                            }
                                        }
                                    } else {
                                        toolContext.approvedTools.remove(call.name)
                                        toolResponses.add(
                                            SessionToolResponseItem(
                                                callId = call.callId,
                                                toolName = call.name,
                                                payload = JSONObject().apply {
                                                    put("success", false)
                                                    put("cancelled_by_user", true)
                                                    put("user_answer", userAnswer)
                                                },
                                                isEphemeralScreenData = false
                                            )
                                        )
                                    }
                                } else {
                                    toolResponses.add(
                                        SessionToolResponseItem(
                                            callId = call.callId,
                                            toolName = call.name,
                                            payload = JSONObject().apply { put("user_answer", userAnswer) },
                                            isEphemeralScreenData = false
                                        )
                                    )
                                }
                            }

                            is ToolExecutionOutcome.Finish -> {
                                val stuckOnEmptySettingsSearch = lastObservedDomPkg == "com.android.settings.intelligence" && (
                                    lastObservedDomCount in 0..6 ||
                                        lastObservedDomText.contains("Son arama yok", ignoreCase = true) ||
                                        lastObservedDomText.contains("No recent searches", ignoreCase = true)
                                    )
                                val missingEvidenceAfterUi = usedUiActions && outcome.evidence.isBlank() && !lastToolWasScreenshot
                                val unverifiedUiFinish = usedUiActions && outcome.succeeded && !hasRejectedPrematureFinish &&
                                    (stuckOnEmptySettingsSearch || lastToolFailed || missingEvidenceAfterUi)

                                if (unverifiedUiFinish) {
                                    hasRejectedPrematureFinish = true
                                    AgentLogger.log(
                                        category = LogCategory.ERROR,
                                        title = if (isTr) "Doğrulanmamış bitiş reddedildi" else "Unverified finish_task rejected",
                                        detail = "pkg=$lastObservedDomPkg count=$lastObservedDomCount failed=$lastToolFailed evidence=${outcome.evidence}"
                                    )
                                    toolResponses.add(
                                        SessionToolResponseItem(
                                            callId = call.callId,
                                            toolName = call.name,
                                            payload = JSONObject().apply {
                                                put("rejected", true)
                                                put(
                                                    "error",
                                                    "FINISH REJECTED: The latest screen ($lastObservedDomPkg, $lastObservedDomCount items) does NOT show the requested task completed. Search using Device System UI Language or press BACK and navigate via visible menu categories, then verify on screen before calling finish_task(succeeded=true). If unable, call finish_task(succeeded=false)."
                                                )
                                            },
                                            isEphemeralScreenData = false
                                        )
                                    )
                                } else {
                                    AgentLogger.log(
                                        LogCategory.SESSION,
                                        if (isTr) "Görev tamamlandı" else "Task completed",
                                        outcome.summary
                                    )
                                    hapticEngine.playHeuristicHit()
                                    handleTaskFinished(outcome.summary, outcome.succeeded, a11y, bringToFrontOnFinish)
                                    return@coroutineScope true
                                }
                            }
                        }
                    }

                    if (toolResponses.isNotEmpty()) {
                        session.appendToolResponses(toolResponses)
                    }
                }
            }
        }

        val isTrFinal = preferences.appLanguage == "tr"
        val limitMsg = if (isTrFinal) {
            "Maksimum $maxTurns adım sınırına ulaşıldığı için işlem durduruldu."
        } else {
            "Stopped because the maximum limit of $maxTurns steps was reached."
        }
        val finalMsg = if (isCancelled) {
            if (isTrFinal) "İşlem durduruldu." else "Action stopped."
        } else {
            AgentLogger.log(
                category = LogCategory.ERROR,
                title = if (isTrFinal) "Adım Sınırına Ulaşıldı" else "Max Steps Reached",
                detail = limitMsg
            )
            voiceManager.speak(limitMsg)
            limitMsg
        }
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.STANDBY,
            lastAction = finalMsg,
            pendingQuestion = null
        )
        if (isCancelled || turn >= maxTurns) {
            WakeWordService.resumeAfterExternalMic()
        }
        return@coroutineScope !isCancelled
    }

    private suspend fun handleTaskFinished(
        summary: String,
        succeeded: Boolean,
        a11y: AiAccessibilityService,
        bringToFrontOnFinish: Boolean
    ) {
        val isTr = preferences.appLanguage == "tr"
        val lCtx = AgentPreferences.localizedContext(context, preferences.appLanguage)
        val doneTitle = lCtx.getString(
            if (succeeded) com.odkan.android.agent.R.string.completion_default_title
            else com.odkan.android.agent.R.string.completion_failed_title
        )
        _telemetry.value = _telemetry.value.copy(
            state = if (succeeded) AgentTelemetryState.STANDBY else AgentTelemetryState.ERROR_SELF_HEALING,
            lastAction = summary,
            pendingQuestion = null,
            completionPopup = CompletionPopupState(title = doneTitle, summary = summary, succeeded = succeeded)
        )

        val lead = if (succeeded) {
            if (isTr) "İsteğiniz yerine getirilmiştir." else "Your request has been completed."
        } else {
            if (isTr) "İşlem tamamlanamadı." else "Could not complete your request."
        }

        if (bringToFrontOnFinish) {
            val spoken = "$lead $summary"
            voiceManager.speak(spoken)
            WakeWordService.resumeAfterExternalMic()
            bringAppToFront()
            return
        }

        // Arka plandan başlatıldıysa: yalnızca gerçekten başka bir uygulama açıksa kapatmayı teklif et
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePkg = context.packageManager
            .resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
        val activePkg = _telemetry.value.currentPackage
        val openedAnotherApp = activePkg.isNotBlank() &&
            activePkg != context.packageName &&
            activePkg != homePkg &&
            activePkg != "com.android.systemui"

        if (!openedAnotherApp) {
            val spoken = "$lead $summary"
            voiceManager.speak(spoken)
            WakeWordService.resumeAfterExternalMic()
            return
        }

        val askClose = if (isTr) {
            "$lead $summary. Açık uygulamayı kapatıp ana ekrana döneyim mi?"
        } else {
            "$lead $summary. Should I close the app and return home?"
        }
        voiceManager.speakAndWait(askClose)
        val reply = WakeWordService.captureBackgroundAnswer(timeoutMs = 9000L)?.lowercase().orEmpty()
        val shouldClose = listOf("evet", "kapat", "kapa", "tamam", "dön", "don", "olur", "ok", "yes", "close", "home", "sure")
            .any { reply.contains(it) }
        if (shouldClose) {
            a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            voiceManager.speak(if (isTr) "Ana ekrana dönüldü." else "Returned to home screen.")
        }
        WakeWordService.resumeAfterExternalMic()
    }

    fun shutdown() {
        isCancelled = true
        val jobToCancel = activeGoalJob
        activeGoalJob = null
        jobToCancel?.cancel()
        pendingAnswerDeferred?.cancel()
        pendingAnswerDeferred = null
        voiceManager.stop()
        audioIsolationManager.rollbackAll()
        virtualDisplayManager.release()
        WakeWordService.resumeAfterExternalMic()
        val isTr = preferences.appLanguage == "tr"
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.STANDBY,
            activeDisplayId = -1,
            pendingQuestion = null,
            lastAction = if (isTr) "İşlem durduruldu." else "Action stopped."
        )
    }
}
