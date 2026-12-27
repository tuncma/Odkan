package com.odkan.android.agent.engine

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import com.odkan.android.agent.runtime.tools.AddCalendarEventTool
import com.odkan.android.agent.runtime.tools.AskUserTool
import com.odkan.android.agent.runtime.tools.CaptureScreenTool
import com.odkan.android.agent.runtime.tools.ClearNotificationsTool
import com.odkan.android.agent.runtime.tools.ClickNodeTool
import com.odkan.android.agent.runtime.tools.ControlVolumeMediaTool
import com.odkan.android.agent.runtime.tools.DeleteFileTool
import com.odkan.android.agent.runtime.tools.DownloadFileTool
import com.odkan.android.agent.runtime.tools.FinishTaskTool
import com.odkan.android.agent.runtime.tools.GetDeviceContextTool
import com.odkan.android.agent.runtime.tools.GetLocationTool
import com.odkan.android.agent.runtime.tools.GetStorageInfoTool
import com.odkan.android.agent.runtime.tools.LaunchAppTool
import com.odkan.android.agent.runtime.tools.ListFilesTool
import com.odkan.android.agent.runtime.tools.ListInstalledAppsTool
import com.odkan.android.agent.runtime.tools.ListScheduledTasksTool
import com.odkan.android.agent.runtime.tools.MakePhoneCallTool
import com.odkan.android.agent.runtime.tools.MoveFileTool
import com.odkan.android.agent.runtime.tools.OpenFileTool
import com.odkan.android.agent.runtime.tools.OpenMapWithRouteTool
import com.odkan.android.agent.runtime.tools.OpenSystemSettingsTool
import com.odkan.android.agent.runtime.tools.OpenUrlTool
import com.odkan.android.agent.runtime.tools.PressKeyTool
import com.odkan.android.agent.runtime.tools.ReadCalendarEventsTool
import com.odkan.android.agent.runtime.tools.ReadNotificationsTool
import com.odkan.android.agent.runtime.tools.ReadScreenDomTool
import com.odkan.android.agent.runtime.tools.ReadSmsTool
import com.odkan.android.agent.runtime.tools.ReadTextFileTool
import com.odkan.android.agent.runtime.tools.RecallTool
import com.odkan.android.agent.runtime.tools.RememberTool
import com.odkan.android.agent.runtime.tools.ScrollScreenTool
import com.odkan.android.agent.runtime.tools.SearchContactsTool
import com.odkan.android.agent.runtime.tools.CancelScheduledTaskTool
import com.odkan.android.agent.runtime.tools.SendSmsTool
import com.odkan.android.agent.runtime.tools.SetAlarmTool
import com.odkan.android.agent.runtime.tools.ScheduleTaskTool
import com.odkan.android.agent.runtime.tools.SetTimerTool
import com.odkan.android.agent.runtime.tools.TapCoordsTool
import com.odkan.android.agent.runtime.tools.ToggleFlashlightTool
import com.odkan.android.agent.runtime.tools.ToolExecutionContext
import com.odkan.android.agent.runtime.tools.ToolExecutionOutcome
import com.odkan.android.agent.runtime.tools.TypeTextTool
import com.odkan.android.agent.runtime.tools.WaitTool
import com.odkan.android.agent.runtime.tools.WriteTextFileTool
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
    val title: String = "İsteğiniz Yerine Getirilmiştir",
    val summary: String,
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
            ListInstalledAppsTool,
            ListFilesTool,
            OpenUrlTool,
            OpenFileTool,
            ReadTextFileTool,
            WriteTextFileTool,
            DownloadFileTool,
            DeleteFileTool,
            MoveFileTool,
            GetStorageInfoTool,
            GetLocationTool,
            OpenMapWithRouteTool,
            SendSmsTool,
            ReadSmsTool,
            RecallTool,
            RememberTool,
            GetDeviceContextTool,
            ReadNotificationsTool,
            ClearNotificationsTool,
            SearchContactsTool,
            ReadCalendarEventsTool,
            AddCalendarEventTool,
            SetAlarmTool,
            SetTimerTool,
            ToggleFlashlightTool,
            ControlVolumeMediaTool,
            MakePhoneCallTool,
            ReadScreenDomTool,
            CaptureScreenTool,
            LaunchAppTool,
            OpenSystemSettingsTool,
            ClickNodeTool,
            TapCoordsTool,
            TypeTextTool,
            ScrollScreenTool,
            PressKeyTool,
            WaitTool,
            AskUserTool,
            ScheduleTaskTool,
            ListScheduledTasksTool,
            CancelScheduledTaskTool,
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
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.REASONING,
            pendingQuestion = null,
            lastAction = "Yanıtınız iletildi: $trimmed"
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
            onAppLaunched = { pkg ->
                if (mode == AgentExecutionMode.VIRTUAL_DISPLAY) {
                    audioIsolationManager.isolatePackageAudio(pkg)
                }
                _telemetry.value = _telemetry.value.copy(currentPackage = pkg)
            }
        )

        val nowStr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm (EEEE)", if (isTr) java.util.Locale("tr") else java.util.Locale.US).format(java.util.Date())
        val langName = if (isTr) "Turkish (Türkçe)" else "English"
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val lockState = if (km?.isKeyguardLocked == true) "LOCKED" else "UNLOCKED"
        val initialPrompt = """
            User Request: "$userGoal"
            Preferred Language: $langName
            Device Lock State: $lockState
            Local Time: $nowStr
        """.trimIndent()

        AgentLogger.log(
            category = LogCategory.SESSION,
            title = "Yeni oturum başlatıldı",
            detail = "Hedef: \"$userGoal\" | Mod: $mode"
        )

        val session = AgentSession(initialPrompt)
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.REASONING,
            activeDisplayId = targetDisplayId,
            currentPackage = "",
            pendingQuestion = null,
            completionPopup = null,
            lastAction = "Oturum başlatıldı: \"$userGoal\""
        )

        val maxTurns = 25
        var turn = 0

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
                voiceManager.speak(retryMessage, flush = true)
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
                    AgentLogger.log(LogCategory.SESSION, "Oturum tamamlandı (Metin)", result.text)
                    handleTaskFinished(result.text, a11y, bringToFrontOnFinish)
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
                                val domObj = outcome.responsePayload.optJSONObject("screen_dom")
                                val domCount = domObj?.optInt("count", -1)
                                if (domObj != null && domCount != null && domCount > 0) {
                                    val uiHash = "${domObj.optString("pkg")}:${domObj.optString("dom").hashCode()}"
                                    when (loopGuard.evaluateState(uiHash)) {
                                        LoopGuardStatus.STUCK_DETECTED -> {
                                            AgentLogger.log(LogCategory.ERROR, "Döngü tespit edildi, kurtarma deneniyor", uiHash)
                                            loopGuard.attemptSelfHealing(domObj.optString("pkg"))
                                        }
                                        LoopGuardStatus.CIRCUIT_BREAKER_TRIPPED -> {
                                            AgentLogger.log(LogCategory.ERROR, "Döngü kesici (Circuit Breaker) tetiklendi", uiHash)
                                            _telemetry.value = _telemetry.value.copy(
                                                state = AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED,
                                                lastAction = if (isTr) "Aynı ekranda takılı kalındı, işlem durduruldu." else "Stuck on the same screen, stopped."
                                            )
                                            WakeWordService.resumeAfterExternalMic()
                                            return@coroutineScope false
                                        }
                                        LoopGuardStatus.HEALTHY -> {}
                                    }
                                }
                                val logDetail = buildString {
                                    append("Args: ${call.args}")
                                    if (domCount != null && domCount >= 0) {
                                        val pkg = domObj.optString("pkg").orEmpty()
                                        append(" | Ekran: $pkg ($domCount öğe)")
                                    }
                                    if (outcome.responsePayload.has("error")) {
                                        append(" | Hata: ${outcome.responsePayload.optString("error")}")
                                    }
                                }
                                AgentLogger.log(
                                    category = LogCategory.TOOL,
                                    title = "Araç: ${call.name}",
                                    detail = logDetail,
                                    durationMs = toolElapsed
                                )
                                outcome.statusMessage?.let { msg ->
                                    _telemetry.value = _telemetry.value.copy(lastAction = msg)
                                }
                                outcome.voiceMessage?.let { vMsg ->
                                    voiceManager.speak(vMsg)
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
                                    title = "Kullanıcıya soruldu",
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
                                    title = "Kullanıcı yanıtı alındı",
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
                                                approvedOutcome.voiceMessage?.let { vMsg -> voiceManager.speak(vMsg) }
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
                                                AgentLogger.log(LogCategory.SESSION, "Görev tamamlandı", approvedOutcome.summary)
                                                hapticEngine.playHeuristicHit()
                                                handleTaskFinished(approvedOutcome.summary, a11y, bringToFrontOnFinish)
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
                                AgentLogger.log(LogCategory.SESSION, "Görev tamamlandı", outcome.summary)
                                hapticEngine.playHeuristicHit()
                                handleTaskFinished(outcome.summary, a11y, bringToFrontOnFinish)
                                return@coroutineScope true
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
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.STANDBY,
            lastAction = if (isCancelled) {
                if (isTrFinal) "İşlem durduruldu." else "Action stopped."
            } else {
                if (isTrFinal) "Oturum adım sınırına ulaştı." else "Session reached maximum steps."
            },
            pendingQuestion = null
        )
        if (isCancelled || turn >= maxTurns) {
            WakeWordService.resumeAfterExternalMic()
        }
        return@coroutineScope !isCancelled
    }

    private suspend fun handleTaskFinished(
        summary: String,
        a11y: AiAccessibilityService,
        bringToFrontOnFinish: Boolean
    ) {
        val isTr = preferences.appLanguage == "tr"
        val lCtx = AgentPreferences.localizedContext(context, preferences.appLanguage)
        val doneTitle = lCtx.getString(com.odkan.android.agent.R.string.completion_default_title)
        _telemetry.value = _telemetry.value.copy(
            state = AgentTelemetryState.STANDBY,
            lastAction = summary,
            pendingQuestion = null,
            completionPopup = CompletionPopupState(title = doneTitle, summary = summary)
        )

        if (bringToFrontOnFinish) {
            val spoken = if (isTr) "İsteğiniz yerine getirilmiştir. $summary" else "Your request has been completed. $summary"
            voiceManager.speak(spoken)
            WakeWordService.resumeAfterExternalMic()
            bringAppToFront()
            return
        }

        // Arka plandan başlatıldıysa: yalnızca gerçekten başka bir uygulama açıldıysa kapatmayı teklif et
        val openedAnotherApp = _telemetry.value.currentPackage.isNotBlank() &&
            _telemetry.value.currentPackage != context.packageName

        if (!openedAnotherApp) {
            val spoken = if (isTr) "İsteğiniz yerine getirilmiştir. $summary" else "Your request has been completed. $summary"
            voiceManager.speak(spoken)
            WakeWordService.resumeAfterExternalMic()
            return
        }

        val askClose = if (isTr) {
            "İsteğiniz yerine getirilmiştir. $summary. Açık uygulamayı kapatıp ana ekrana döneyim mi?"
        } else {
            "Your request has been completed. $summary. Should I close the app and return home?"
        }
        voiceManager.speakAndWait(askClose)
        val reply = WakeWordService.captureBackgroundAnswer(timeoutMs = 6000L)?.lowercase().orEmpty()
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
