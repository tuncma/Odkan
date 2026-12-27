package com.odkan.android.agent.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.odkan.android.agent.R
import com.odkan.android.agent.designsystem.AgentTelemetryHudBadge
import com.odkan.android.agent.designsystem.AgentTelemetryState
import com.odkan.android.agent.designsystem.OdkanIcons
import com.odkan.android.agent.designsystem.OdkanTheme
import com.odkan.android.agent.engine.CompletionPopupState
import com.odkan.android.agent.engine.UniversalAgentOrchestrator
import com.odkan.android.agent.runtime.audio.WakeWordService
import com.odkan.android.agent.runtime.privileged.PermissionUtils
import com.odkan.android.agent.settings.AgentExecutionMode
import com.odkan.android.agent.settings.AgentPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DashboardScreen(
    orchestrator: UniversalAgentOrchestrator,
    preferences: AgentPreferences,
    voiceTriggerCounter: Int = 0,
    speakGreetingOnTrigger: Boolean = false,
    onOpenSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit
) {
    val telemetry by orchestrator.telemetry.collectAsState()
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    var userGoalInput by remember { mutableStateOf("") }
    var selectedExecutionMode by remember { mutableStateOf(preferences.executionMode) }
    var pendingVoiceConfirmation by remember { mutableStateOf<String?>(null) }
    val isAgentEnabled by AgentPreferences.isAgentEnabledFlow.collectAsState()
    val appLanguage by AgentPreferences.appLanguageFlow.collectAsState()
    val sttLang = if (appLanguage == "tr") "tr-TR" else "en-US"

    val voiceManager = orchestrator.voiceManager

    var isA11yActive by remember {
        mutableStateOf(PermissionUtils.isAccessibilityPermissionGranted(context))
    }
    var isOverlayActive by remember {
        mutableStateOf(PermissionUtils.isOverlayPermissionGranted(context))
    }
    var isNotifAccessActive by remember {
        mutableStateOf(PermissionUtils.isNotificationAccessGranted(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isA11yActive = PermissionUtils.isAccessibilityPermissionGranted(context)
                isOverlayActive = PermissionUtils.isOverlayPermissionGranted(context)
                isNotifAccessActive = PermissionUtils.isNotificationAccessGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val confirmVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        WakeWordService.resumeAfterExternalMic()
        val pendingCmd = pendingVoiceConfirmation ?: return@rememberLauncherForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            val reply = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.lowercase().orEmpty()
            val tokens = reply.lowercase().split(Regex("[^a-zçğıöşü0-9]+")).filter { it.isNotEmpty() }
            val rejectTokens = setOf("hayır", "hayir", "iptal", "dur", "vazgeç", "vazgec", "yapma", "yok", "gönderme", "gonderme", "no", "cancel", "stop", "abort", "not", "dont", "don't")
            val acceptTokens = setOf("evet", "başla", "basla", "tamam", "onay", "olur", "ok", "yap", "gönder", "gonder", "yes", "start", "confirm", "go", "sure")
            val isRejected = tokens.any { it in rejectTokens }
            val isConfirmed = !isRejected && tokens.any { it in acceptTokens }

            if (isConfirmed) {
                pendingVoiceConfirmation = null
                coroutineScope.launch {
                    orchestrator.executeAutonomousGoal(
                        userGoal = pendingCmd,
                        mode = selectedExecutionMode
                    )
                }
            } else if (isRejected) {
                pendingVoiceConfirmation = null
                voiceManager.speak(context.getString(R.string.voice_cancelled))
            } else {
                pendingVoiceConfirmation = null
            }
        }
    }

    val speechRecognizerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spokenText.isNullOrBlank()) {
                userGoalInput = spokenText
                pendingVoiceConfirmation = spokenText
                coroutineScope.launch {
                    delay(350)
                    if (pendingVoiceConfirmation != spokenText) return@launch
                    val askStr = if (appLanguage == "tr") {
                        "$spokenText. İşlemlere başlayayım mı?"
                    } else {
                        "$spokenText. Should I start?"
                    }
                    voiceManager.speakAndWait(askStr)
                    if (pendingVoiceConfirmation != spokenText) return@launch
                    val confirmIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttLang)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.voice_confirm_prompt))
                    }
                    try {
                        confirmVoiceLauncher.launch(confirmIntent)
                    } catch (_: Exception) {
                        WakeWordService.resumeAfterExternalMic()
                    }
                }
            } else {
                WakeWordService.resumeAfterExternalMic()
            }
        } else {
            WakeWordService.resumeAfterExternalMic()
        }
    }

    LaunchedEffect(voiceTriggerCounter) {
        if (voiceTriggerCounter > 0 && isAgentEnabled) {
            WakeWordService.pauseForExternalMic()
            if (speakGreetingOnTrigger) {
                val greeting = preferences.wakeWordGreeting.ifBlank { context.getString(R.string.voice_default_greeting) }
                voiceManager.speakAndWait(greeting)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttLang)
                putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.voice_listening_prompt))
            }
            try {
                speechRecognizerLauncher.launch(intent)
            } catch (_: Exception) {
                WakeWordService.resumeAfterExternalMic()
            }
        }
    }

    telemetry.completionPopup?.let { popup ->
        LaunchedEffect(popup.timestamp) {
            delay(4000)
            orchestrator.dismissCompletionPopup()
        }
        CompletionPopupDialog(
            popup = popup,
            onDismiss = { orchestrator.dismissCompletionPopup() }
        )
    }

    val isTaskRunning = telemetry.state == AgentTelemetryState.REASONING ||
        telemetry.state == AgentTelemetryState.VIRTUAL_DISPLAY_ACTIVE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // 1. Sade Üst Başlık ve Durum Rozeti
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = stringResource(id = R.string.dashboard_title),
                    style = typography.displayMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(id = R.string.dashboard_subtitle),
                    style = typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            Spacer(modifier = Modifier.width(8.dp))
            AgentTelemetryHudBadge(state = telemetry.state, isEnabled = isAgentEnabled)
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 2. Orta Akış Alanı (Asistan Etkileşimi)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!isAgentEnabled) {
                SetupBannerCard(
                    title = stringResource(id = R.string.agent_disabled_banner_title),
                    description = stringResource(id = R.string.agent_disabled_banner_desc),
                    actionText = stringResource(id = R.string.btn_enable_agent),
                    onAction = { preferences.isAgentEnabled = true }
                )
            } else if (!isA11yActive) {
                SetupBannerCard(
                    title = stringResource(id = R.string.permission_banner_title),
                    description = stringResource(id = R.string.permission_banner_desc),
                    actionText = stringResource(id = R.string.btn_enable_a11y),
                    onAction = onOpenAccessibilitySettings
                )
            } else if (!isOverlayActive) {
                SetupBannerCard(
                    title = stringResource(id = R.string.permission_overlay_title),
                    description = stringResource(id = R.string.settings_overlay_permission_needed),
                    actionText = stringResource(id = R.string.btn_enable_a11y),
                    onAction = onOpenOverlaySettings
                )
            } else if (!isNotifAccessActive) {
                SetupBannerCard(
                    title = stringResource(id = R.string.perm_notif_title),
                    description = stringResource(id = R.string.perm_notif_desc),
                    actionText = stringResource(id = R.string.perm_grant_btn),
                    onAction = {
                        context.startActivity(
                            Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                )
            }

            pendingVoiceConfirmation?.let { commandToConfirm ->
                VoiceConfirmationCard(
                    commandText = commandToConfirm,
                    onConfirm = {
                        pendingVoiceConfirmation = null
                        voiceManager.stop()
                        WakeWordService.resumeAfterExternalMic()
                        coroutineScope.launch {
                            orchestrator.executeAutonomousGoal(
                                userGoal = commandToConfirm,
                                mode = selectedExecutionMode
                            )
                        }
                    },
                    onCancel = {
                        pendingVoiceConfirmation = null
                        voiceManager.stop()
                        WakeWordService.resumeAfterExternalMic()
                    }
                )
            }

            telemetry.pendingQuestion?.let { pending ->
                AskUserCard(
                    question = pending.question,
                    options = pending.options,
                    onAnswer = { answer -> orchestrator.submitUserAnswer(answer) }
                )
            }

            if (isTaskRunning || telemetry.lastAction.isNotEmpty() || telemetry.state == AgentTelemetryState.ERROR_SELF_HEALING) {
                AssistantStatusCard(
                    state = telemetry.state,
                    currentPackage = telemetry.currentPackage,
                    lastAction = telemetry.lastAction
                )
            } else if (pendingVoiceConfirmation == null && telemetry.pendingQuestion == null) {
                Spacer(modifier = Modifier.height(24.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.hero_prompt_title),
                        style = typography.displayLarge,
                        color = colors.textPrimary
                    )

                    val pharmacyText = stringResource(id = R.string.chip_pharmacy)
                    val pharmacyPrompt = stringResource(id = R.string.chip_pharmacy_prompt)
                    val whatsappText = stringResource(id = R.string.chip_whatsapp)
                    val whatsappPrompt = stringResource(id = R.string.chip_whatsapp_prompt)
                    val routeText = stringResource(id = R.string.chip_route)
                    val routePrompt = stringResource(id = R.string.chip_route_prompt)
                    val alarmText = stringResource(id = R.string.chip_alarm)
                    val alarmPrompt = stringResource(id = R.string.chip_alarm_prompt)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            pharmacyText to pharmacyPrompt,
                            whatsappText to whatsappPrompt,
                            routeText to routePrompt,
                            alarmText to alarmPrompt
                        ).forEach { (chipLabel, prompt) ->
                            QuickChip(
                                label = chipLabel,
                                onClick = { userGoalInput = prompt }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 3. Alt Giriş Alanı (Mod Seçici + Tek Dinamik Butonlu Komut Çubuğu)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExecutionModeSelector(
                selectedMode = selectedExecutionMode,
                onModeSelected = { mode ->
                    selectedExecutionMode = mode
                    preferences.executionMode = mode
                }
            )

            ComposerDock(
                value = userGoalInput,
                onValueChange = { userGoalInput = it },
                isTaskRunning = isTaskRunning,
                isA11yActive = isA11yActive && isAgentEnabled,
                onMicClick = {
                    if (!isAgentEnabled) return@ComposerDock
                    WakeWordService.pauseForExternalMic()
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttLang)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.voice_listening_prompt))
                    }
                    try {
                        speechRecognizerLauncher.launch(intent)
                    } catch (_: Exception) {
                        WakeWordService.resumeAfterExternalMic()
                    }
                },
                onSendClick = {
                    if (userGoalInput.isNotBlank()) {
                        val goal = userGoalInput
                        userGoalInput = ""
                        coroutineScope.launch {
                            orchestrator.executeAutonomousGoal(
                                userGoal = goal,
                                mode = selectedExecutionMode
                            )
                        }
                    }
                },
                onStopClick = { orchestrator.shutdown() }
            )
        }
    }
}

@Composable
private fun ComposerDock(
    value: String,
    onValueChange: (String) -> Unit,
    isTaskRunning: Boolean,
    isA11yActive: Boolean,
    onMicClick: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surfacePrimary)
            .border(1.dp, colors.outlineHairline, RoundedCornerShape(24.dp))
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.user_goal_placeholder),
                    style = typography.bodyLarge,
                    color = colors.textTertiary,
                    maxLines = 1
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                textStyle = typography.bodyLarge.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accentPrimary),
                maxLines = 4
            )
        }

        val (btnBg, btnFg, icon, desc) = when {
            isTaskRunning -> Quad(
                colors.statusErrorBg,
                colors.statusError,
                OdkanIcons.Stop,
                stringResource(id = R.string.btn_emergency_stop)
            )
            value.isNotBlank() -> Quad(
                if (isA11yActive) colors.accentPrimary else colors.surfaceSubtle,
                if (isA11yActive) colors.onAccentPrimary else colors.textTertiary,
                OdkanIcons.Send,
                stringResource(id = R.string.btn_execute_goal)
            )
            else -> Quad(
                colors.accentPrimary,
                colors.onAccentPrimary,
                OdkanIcons.Mic,
                stringResource(id = R.string.btn_voice_input)
            )
        }

        IconButton(
            onClick = {
                when {
                    isTaskRunning -> onStopClick()
                    value.isNotBlank() -> if (isA11yActive) onSendClick()
                    else -> onMicClick()
                }
            },
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(btnBg)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = desc,
                tint = btnFg,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun AssistantStatusCard(
    state: AgentTelemetryState,
    currentPackage: String,
    lastAction: String
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    val isError = state == AgentTelemetryState.ERROR_SELF_HEALING

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (isError) colors.statusErrorBg else colors.surfacePrimary)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (currentPackage.isNotBlank()) {
            Text(
                text = currentPackage,
                style = typography.labelMicro,
                color = colors.textSecondary
            )
        }
        Text(
            text = lastAction.ifEmpty { stringResource(id = R.string.telemetry_waiting_task) },
            style = typography.bodyLarge,
            color = if (isError) colors.statusError else colors.textPrimary
        )
    }
}

@Composable
fun ExecutionModeSelector(
    selectedMode: AgentExecutionMode,
    onModeSelected: (AgentExecutionMode) -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceSubtle)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ModeSegment(
            label = stringResource(id = R.string.chip_mode_virtual),
            icon = OdkanIcons.VirtualDisplay,
            selected = selectedMode == AgentExecutionMode.VIRTUAL_DISPLAY,
            onClick = { onModeSelected(AgentExecutionMode.VIRTUAL_DISPLAY) },
            modifier = Modifier.weight(1f)
        )
        ModeSegment(
            label = stringResource(id = R.string.chip_mode_primary),
            icon = OdkanIcons.PrimaryDisplay,
            selected = selectedMode == AgentExecutionMode.PRIMARY_DISPLAY,
            onClick = { onModeSelected(AgentExecutionMode.PRIMARY_DISPLAY) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ModeSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.surfacePrimary else colors.surfaceSubtle)
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.accentPrimary else colors.textSecondary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = typography.labelMicro.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) colors.textPrimary else colors.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
fun SetupBannerCard(
    title: String,
    description: String,
    actionText: String,
    onAction: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.statusAttentionBg)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = OdkanIcons.AccessibilityTap,
                contentDescription = null,
                tint = colors.statusAttention,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = typography.titleLarge,
                color = colors.statusAttention
            )
        }

        Text(
            text = description,
            style = typography.bodySmall,
            color = colors.textSecondary
        )

        Button(
            onClick = onAction,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.statusAttention,
                contentColor = colors.onAccentPrimary
            )
        ) {
            Text(
                text = actionText,
                style = typography.titleTechnical.copy(fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
fun QuickChip(
    label: String,
    onClick: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(colors.surfaceSubtle)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            style = typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = colors.textPrimary
        )
    }
}

@Composable
fun AskUserCard(
    question: String,
    options: List<String>,
    onAnswer: (String) -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    var replyText by remember(question) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfacePrimary)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = OdkanIcons.Voice,
                contentDescription = null,
                tint = colors.accentWarm,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(id = R.string.ask_user_title),
                style = typography.titleLarge,
                color = colors.accentWarm
            )
        }

        Text(
            text = question,
            style = typography.bodyLarge,
            color = colors.textPrimary
        )

        if (options.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { option ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(colors.surfaceSelected)
                            .clickable { onAnswer(option) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = option,
                            style = typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = colors.accentPrimary
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = replyText,
                onValueChange = { replyText = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = stringResource(id = R.string.ask_user_placeholder),
                        style = typography.bodySmall,
                        color = colors.textTertiary
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.bgCanvas,
                    unfocusedContainerColor = colors.bgCanvas,
                    focusedBorderColor = colors.accentPrimary,
                    unfocusedBorderColor = colors.outlineHairline,
                    cursorColor = colors.accentPrimary
                ),
                shape = RoundedCornerShape(14.dp)
            )

            Button(
                onClick = { if (replyText.isNotBlank()) onAnswer(replyText) },
                enabled = replyText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentPrimary,
                    contentColor = colors.onAccentPrimary
                )
            ) {
                Text(
                    text = stringResource(id = R.string.ask_user_send),
                    style = typography.titleTechnical
                )
            }
        }
    }
}

@Composable
fun VoiceConfirmationCard(
    commandText: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceSelected)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(id = R.string.voice_confirm_question),
            style = typography.titleLarge,
            color = colors.accentPrimary
        )
        Text(
            text = "\"$commandText\"",
            style = typography.bodyLarge,
            color = colors.textPrimary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(text = stringResource(id = R.string.voice_confirm_no), style = typography.titleTechnical, color = colors.textSecondary)
            }
            Button(
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentPrimary,
                    contentColor = colors.onAccentPrimary
                )
            ) {
                Text(text = stringResource(id = R.string.voice_confirm_yes), style = typography.titleTechnical)
            }
        }
    }
}

@Composable
fun CompletionPopupDialog(
    popup: CompletionPopupState,
    onDismiss: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onDismiss() },
            shape = RoundedCornerShape(24.dp),
            color = colors.surfacePrimary,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(colors.statusReadyBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = OdkanIcons.CheckCircle,
                        contentDescription = null,
                        tint = colors.statusReady,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Text(
                    text = popup.title,
                    style = typography.titleLarge,
                    color = colors.textPrimary
                )

                if (popup.summary.isNotBlank()) {
                    Text(
                        text = popup.summary,
                        style = typography.bodyLarge.copy(fontSize = 14.sp),
                        color = colors.textSecondary
                    )
                }

                Text(
                    text = stringResource(id = R.string.completion_auto_close),
                    style = typography.labelMicro,
                    color = colors.textTertiary
                )
            }
        }
    }
}
