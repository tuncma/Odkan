package com.odkan.android.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.odkan.android.agent.BuildConfig
import com.odkan.android.agent.R
import com.odkan.android.agent.designsystem.OdkanIcons
import com.odkan.android.agent.designsystem.OdkanTheme
import com.odkan.android.agent.engine.UniversalAgentOrchestrator
import com.odkan.android.agent.runtime.audio.VoskModelManager
import com.odkan.android.agent.runtime.audio.WakeWordService
import com.odkan.android.agent.runtime.overlay.FloatingMicOverlayService
import com.odkan.android.agent.runtime.privileged.PermissionUtils
import com.odkan.android.agent.settings.AgentExecutionMode
import com.odkan.android.agent.settings.AgentPreferences
import com.odkan.android.agent.settings.LlmModelDiscoveryService
import com.odkan.android.agent.settings.LlmModelFetchResult
import com.odkan.android.agent.settings.LlmModelOption
import com.odkan.android.agent.settings.LlmProviderProfile
import com.odkan.android.agent.settings.LlmProviderType
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun SettingsScreen(
    preferences: AgentPreferences,
    orchestrator: UniversalAgentOrchestrator? = null,
    onNavigateBack: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    var profiles by remember { mutableStateOf(preferences.getProfiles()) }
    var activeProfileId by remember { mutableStateOf(preferences.activeProfileId) }
    var autoFailoverEnabled by remember { mutableStateOf(preferences.autoFailoverEnabled) }
    var selectedExecutionMode by remember { mutableStateOf(preferences.executionMode) }

    // Profil Düzenleyici Durumu
    var isEditing by remember { mutableStateOf(profiles.isEmpty()) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editorType by remember { mutableStateOf(LlmProviderType.GEMINI) }
    var editorName by remember { mutableStateOf(LlmProviderType.GEMINI.displayName) }
    var editorBaseUrl by remember { mutableStateOf(LlmProviderType.GEMINI.defaultBaseUrl) }
    var editorApiKey by remember { mutableStateOf("") }
    var editorModelId by remember { mutableStateOf(AgentPreferences.DEFAULT_MODEL) }
    var isApiKeyVisible by remember { mutableStateOf(false) }

    var fetchedModels by remember { mutableStateOf<List<LlmModelOption>>(emptyList()) }
    var modelFilterQuery by remember { mutableStateOf("") }
    var isLoadingModels by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }

    val appLanguage by AgentPreferences.appLanguageFlow.collectAsState()
    val isAgentEnabled by AgentPreferences.isAgentEnabledFlow.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasA11yPerm by remember { mutableStateOf(PermissionUtils.isAccessibilityPermissionGranted(context)) }
    var hasNotifPerm by remember { mutableStateOf(PermissionUtils.isNotificationAccessGranted(context)) }
    var hasOverlayPerm by remember { mutableStateOf(PermissionUtils.isOverlayPermissionGranted(context)) }
    var hasBatteryPerm by remember { mutableStateOf(PermissionUtils.isBatteryOptimizationIgnored(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasA11yPerm = PermissionUtils.isAccessibilityPermissionGranted(context)
                hasNotifPerm = PermissionUtils.isNotificationAccessGranted(context)
                hasOverlayPerm = PermissionUtils.isOverlayPermissionGranted(context)
                hasBatteryPerm = PermissionUtils.isBatteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var floatingMicEnabled by remember { mutableStateOf(preferences.floatingMicEnabled) }
    var wakeWordEnabled by remember { mutableStateOf(preferences.wakeWordEnabled) }
    var wakeWordPhrase by remember { mutableStateOf(preferences.wakeWordPhrase) }
    var wakeWordGreeting by remember { mutableStateOf(preferences.wakeWordGreeting) }
    var isVoskModelReady by remember(appLanguage) { mutableStateOf(VoskModelManager.isModelReady(context, appLanguage)) }
    var isDownloadingVosk by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(preferences.exportSettingsJson().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, context.getString(R.string.settings_export_ok), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, e.localizedMessage ?: "Error", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val jsonText = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (preferences.importSettingsJson(jsonText)) {
                    profiles = preferences.getProfiles()
                    activeProfileId = preferences.activeProfileId
                    autoFailoverEnabled = preferences.autoFailoverEnabled
                    selectedExecutionMode = preferences.executionMode
                    floatingMicEnabled = preferences.floatingMicEnabled
                    wakeWordEnabled = preferences.wakeWordEnabled
                    wakeWordPhrase = preferences.wakeWordPhrase
                    wakeWordGreeting = preferences.wakeWordGreeting
                    isEditing = profiles.isEmpty()
                    orchestrator?.voiceManager?.updateLanguage(preferences.appLanguage)
                    if (!preferences.isAgentEnabled || !floatingMicEnabled) {
                        context.stopService(Intent(context, FloatingMicOverlayService::class.java))
                    } else if (PermissionUtils.isOverlayPermissionGranted(context)) {
                        ContextCompat.startForegroundService(context, Intent(context, FloatingMicOverlayService::class.java))
                    }
                    if (!preferences.isAgentEnabled || !wakeWordEnabled) {
                        context.stopService(Intent(context, WakeWordService::class.java))
                    } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
                        VoskModelManager.isModelReady(context, preferences.appLanguage)
                    ) {
                        ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
                    }
                    Toast.makeText(context, context.getString(R.string.settings_import_ok), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, context.getString(R.string.settings_import_err), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, e.localizedMessage ?: "Error", Toast.LENGTH_LONG).show()
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && isVoskModelReady) {
            wakeWordEnabled = true
            preferences.wakeWordEnabled = true
            if (isAgentEnabled) {
                ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
            }
        } else if (!granted) {
            Toast.makeText(context, context.getString(R.string.settings_mic_permission_needed), Toast.LENGTH_SHORT).show()
        }
    }

    fun openNewEditor() {
        editingId = null
        editorType = LlmProviderType.GEMINI
        editorName = LlmProviderType.GEMINI.displayName
        editorBaseUrl = LlmProviderType.GEMINI.defaultBaseUrl
        editorApiKey = ""
        editorModelId = AgentPreferences.DEFAULT_MODEL
        fetchedModels = emptyList()
        modelFilterQuery = ""
        isApiKeyVisible = false
        fetchError = null
        isEditing = true
    }

    fun openEditProfile(p: LlmProviderProfile) {
        editingId = p.id
        editorType = p.providerType
        editorName = p.profileName
        editorBaseUrl = p.baseUrl
        editorApiKey = p.apiKey
        editorModelId = p.modelId
        fetchedModels = emptyList()
        modelFilterQuery = ""
        isApiKeyVisible = false
        fetchError = null
        isEditing = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgOledPure)
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Üst Bar (Alt menü kök sekmesi — geri oku yok)
        Text(
            text = stringResource(id = R.string.settings_title),
            style = typography.displayMedium,
            color = colors.textPrimary
        )

        // 0A. Genel Aktif / Pasif Kartı
        ModernCard(
            title = stringResource(id = R.string.agent_master_toggle_title),
            icon = OdkanIcons.ShieldRollback
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            id = if (isAgentEnabled) R.string.status_active else R.string.status_disabled
                        ),
                        style = typography.titleLarge.copy(fontSize = 15.sp),
                        color = if (isAgentEnabled) colors.statusReady else colors.textSecondary
                    )
                    Text(
                        text = stringResource(
                            id = if (isAgentEnabled) R.string.agent_master_active_desc else R.string.agent_master_passive_desc
                        ),
                        style = typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                Switch(
                    checked = isAgentEnabled,
                    onCheckedChange = { enabled ->
                        preferences.isAgentEnabled = enabled
                        if (!enabled) {
                            orchestrator?.shutdown()
                            context.stopService(Intent(context, WakeWordService::class.java))
                            context.stopService(Intent(context, FloatingMicOverlayService::class.java))
                        } else {
                            if (preferences.floatingMicEnabled && PermissionUtils.isOverlayPermissionGranted(context)) {
                                ContextCompat.startForegroundService(context, Intent(context, FloatingMicOverlayService::class.java))
                            }
                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (preferences.wakeWordEnabled && hasMic && VoskModelManager.isModelReady(context, appLanguage)) {
                                ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
                            }
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onAccentPrimary,
                        checkedTrackColor = colors.accentPrimary
                    )
                )
            }

            Text(
                text = "${BuildConfig.RELEASE_STAGE} V${BuildConfig.VERSION_NAME}",
                style = typography.labelMicro,
                color = colors.textTertiary
            )
        }

        // 0B. Dil Seçimi Kartı (Yeniden Başlatmadan Anında Değişim)
        ModernCard(
            title = stringResource(id = R.string.settings_language_section),
            icon = OdkanIcons.Voice
        ) {
            Text(
                text = stringResource(id = R.string.settings_language_desc),
                style = typography.bodySmall,
                color = colors.textSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceSubtle)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    "tr" to stringResource(id = R.string.lang_turkish),
                    "en" to stringResource(id = R.string.lang_english)
                ).forEach { (code, label) ->
                    val selected = appLanguage == code
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) colors.surfacePrimary else colors.surfaceSubtle)
                            .clickable {
                                preferences.appLanguage = code
                                orchestrator?.voiceManager?.updateLanguage(code)
                                isVoskModelReady = VoskModelManager.isModelReady(context, code)
                                if (wakeWordEnabled) {
                                    context.stopService(Intent(context, WakeWordService::class.java))
                                    if (isAgentEnabled && isVoskModelReady &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    ) {
                                        ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
                                    }
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = typography.bodySmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (selected) colors.accentPrimary else colors.textSecondary
                        )
                    }
                }
            }

            androidx.compose.material3.HorizontalDivider(color = colors.outlineSubtle)

            var speakStepUpdates by remember { mutableStateOf(preferences.speakStepUpdates) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.settings_speak_steps_title),
                        style = typography.bodyLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(id = R.string.settings_speak_steps_desc),
                        style = typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                Switch(
                    checked = speakStepUpdates,
                    onCheckedChange = { checked ->
                        speakStepUpdates = checked
                        preferences.speakStepUpdates = checked
                    }
                )
            }

            androidx.compose.material3.HorizontalDivider(color = colors.outlineSubtle)

            var confirmBeforeRunning by remember { mutableStateOf(preferences.confirmBeforeRunning) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.settings_confirm_request_title),
                        style = typography.bodyLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(id = R.string.settings_confirm_request_desc),
                        style = typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                Switch(
                    checked = confirmBeforeRunning,
                    onCheckedChange = { checked ->
                        confirmBeforeRunning = checked
                        preferences.confirmBeforeRunning = checked
                    }
                )
            }
        }

        // 0C. Sistem İzinleri Kontrol Listesi
        ModernCard(
            title = stringResource(id = R.string.settings_permissions_title),
            icon = OdkanIcons.AccessibilityTap
        ) {
            PermissionRow(
                title = stringResource(id = R.string.perm_a11y_title),
                description = stringResource(id = R.string.perm_a11y_desc),
                granted = hasA11yPerm,
                onGrant = {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )
            PermissionRow(
                title = stringResource(id = R.string.perm_notif_title),
                description = stringResource(id = R.string.perm_notif_desc),
                granted = hasNotifPerm,
                onGrant = {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )
            PermissionRow(
                title = stringResource(id = R.string.perm_overlay_title),
                description = stringResource(id = R.string.perm_overlay_desc),
                granted = hasOverlayPerm,
                onGrant = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
            PermissionRow(
                title = stringResource(id = R.string.perm_battery_title),
                description = stringResource(id = R.string.perm_battery_desc),
                granted = hasBatteryPerm,
                onGrant = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        try {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                }
            )
        }

        // 1. Kart: Kayıtlı Yapay Zeka Sağlayıcıları (Cline tarzı çoklu profil)
        ModernCard(
            title = stringResource(id = R.string.settings_providers_title),
            icon = OdkanIcons.Tune
        ) {
            if (profiles.isEmpty() && !isEditing) {
                Text(
                    text = stringResource(id = R.string.settings_providers_empty),
                    style = typography.bodySmall,
                    color = colors.textTitaniumMuted
                )
            } else {
                var backupCounter = 0
                val orderedMasterId = preferences.getActiveProfile()?.id
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    profiles.forEachIndexed { index, profile ->
                        val isMaster = profile.isEnabled && profile.id == orderedMasterId
                        val roleLabel = when {
                            isMaster -> stringResource(id = R.string.role_master)
                            profile.isEnabled -> {
                                backupCounter += 1
                                stringResource(id = R.string.role_backup, backupCounter)
                            }
                            else -> stringResource(id = R.string.status_disabled)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isMaster) colors.surfaceSelected else colors.surfaceSubtle)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                isMaster -> colors.accentPrimary
                                                profile.isEnabled -> colors.surfacePrimary
                                                else -> colors.outlineHairline
                                            }
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = roleLabel,
                                        style = typography.labelMicro.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = when {
                                            isMaster -> colors.onAccentPrimary
                                            profile.isEnabled -> colors.textPrimary
                                            else -> colors.textTertiary
                                        }
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.profileName,
                                        style = typography.titleLarge.copy(fontSize = 14.sp),
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "${profile.providerType.localizedDisplayName(appLanguage == "tr")} • ${profile.modelId.ifBlank { stringResource(id = R.string.settings_model_unselected) }}",
                                        style = typography.bodySmall.copy(fontSize = 11.sp),
                                        color = colors.textSecondary
                                    )
                                }

                                Switch(
                                    checked = profile.isEnabled,
                                    onCheckedChange = { enabled ->
                                        preferences.toggleProfileEnabled(profile.id, enabled)
                                        profiles = preferences.getProfiles()
                                        activeProfileId = preferences.activeProfileId
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = colors.onAccentPrimary,
                                        checkedTrackColor = colors.accentPrimary
                                    )
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(
                                        onClick = {
                                            preferences.moveProfile(profile.id, -1)
                                            profiles = preferences.getProfiles()
                                            activeProfileId = preferences.activeProfileId
                                        },
                                        enabled = index > 0,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = OdkanIcons.ArrowUp,
                                            contentDescription = null,
                                            tint = if (index > 0) colors.textPrimary else colors.textTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            preferences.moveProfile(profile.id, +1)
                                            profiles = preferences.getProfiles()
                                            activeProfileId = preferences.activeProfileId
                                        },
                                        enabled = index < profiles.lastIndex,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = OdkanIcons.ArrowDown,
                                            contentDescription = null,
                                            tint = if (index < profiles.lastIndex) colors.textPrimary else colors.textTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = stringResource(id = R.string.settings_edit),
                                        style = typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = colors.accentPrimary,
                                        modifier = Modifier
                                            .clickable { openEditProfile(profile) }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                    Text(
                                        text = stringResource(id = R.string.settings_delete),
                                        style = typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = colors.statusError,
                                        modifier = Modifier
                                            .clickable {
                                                preferences.deleteProfile(profile.id)
                                                profiles = preferences.getProfiles()
                                                activeProfileId = preferences.activeProfileId
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (profiles.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.bgCanvas)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(id = R.string.settings_failover_title),
                                    style = typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = stringResource(id = R.string.settings_failover_desc),
                                    style = typography.labelMicro,
                                    color = colors.textSecondary
                                )
                            }
                            Switch(
                                checked = autoFailoverEnabled,
                                onCheckedChange = { checked ->
                                    autoFailoverEnabled = checked
                                    preferences.autoFailoverEnabled = checked
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.onAccentPrimary,
                                    checkedTrackColor = colors.accentPrimary
                                )
                            )
                        }
                    }
                }
            }

            if (!isEditing) {
                OutlinedButton(
                    onClick = { openNewEditor() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colors.accentLaserCyan.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentLaserCyan)
                ) {
                    Text(text = stringResource(id = R.string.settings_add_provider_btn), style = typography.titleTechnical)
                }
            }
        }

        // 2. Profil Ekleme / Düzenleme Formu
        if (isEditing) {
            ModernCard(
                title = stringResource(id = if (editingId == null) R.string.settings_add_provider else R.string.settings_edit_provider),
                icon = OdkanIcons.HeuristicCache
            ) {
                Text(
                    text = stringResource(id = R.string.settings_provider_type),
                    style = typography.bodySmall,
                    color = colors.textTitaniumMuted
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LlmProviderType.values().forEach { type ->
                        val selected = editorType == type
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (selected) colors.accentLaserCyan.copy(alpha = 0.18f) else colors.surfaceContainer)
                                .border(
                                    1.dp,
                                    if (selected) colors.accentLaserCyan else colors.outlineSubtle,
                                    RoundedCornerShape(18.dp)
                                )
                                .clickable {
                                    editorType = type
                                    editorBaseUrl = type.defaultBaseUrl
                                    if (editingId == null) {
                                        editorName = type.localizedDisplayName(appLanguage == "tr")
                                        editorModelId = if (type == LlmProviderType.GEMINI) AgentPreferences.DEFAULT_MODEL else ""
                                    }
                                    fetchedModels = emptyList()
                                    fetchError = null
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = type.localizedDisplayName(appLanguage == "tr"),
                                style = typography.bodySmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (selected) colors.accentLaserCyan else colors.textTitanium
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = editorName,
                    onValueChange = { editorName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(id = R.string.settings_profile_name), style = typography.bodySmall) },
                    singleLine = true,
                    textStyle = typography.bodyLarge.copy(color = colors.textTitanium, fontSize = 14.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainerLow,
                        unfocusedContainerColor = colors.surfaceContainerLowest,
                        focusedBorderColor = colors.accentLaserCyan,
                        unfocusedBorderColor = colors.outlineSubtle,
                        cursorColor = colors.accentLaserCyan
                    ),
                    shape = RoundedCornerShape(10.dp)
                )

                OutlinedTextField(
                    value = editorBaseUrl,
                    onValueChange = { editorBaseUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = editorType.isUrlEditable,
                    label = { Text(stringResource(id = R.string.settings_base_url), style = typography.bodySmall) },
                    singleLine = true,
                    textStyle = typography.bodyLarge.copy(color = colors.textTitanium, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainerLow,
                        unfocusedContainerColor = colors.surfaceContainerLowest,
                        disabledContainerColor = colors.surfaceContainerLowest,
                        focusedBorderColor = colors.accentLaserCyan,
                        unfocusedBorderColor = colors.outlineSubtle,
                        disabledBorderColor = colors.outlineSubtle.copy(alpha = 0.5f),
                        cursorColor = colors.accentLaserCyan
                    ),
                    shape = RoundedCornerShape(10.dp)
                )

                OutlinedTextField(
                    value = editorApiKey,
                    onValueChange = { editorApiKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            text = stringResource(
                                id = if (editorType.requiresApiKey) R.string.settings_api_key else R.string.settings_api_key_optional_local
                            ),
                            style = typography.bodySmall
                        )
                    },
                    visualTransformation = if (isApiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    textStyle = typography.bodyLarge.copy(color = colors.textTitanium, fontSize = 14.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainerLow,
                        unfocusedContainerColor = colors.surfaceContainerLowest,
                        focusedBorderColor = colors.accentLaserCyan,
                        unfocusedBorderColor = colors.outlineSubtle,
                        cursorColor = colors.accentLaserCyan
                    ),
                    shape = RoundedCornerShape(10.dp),
                    trailingIcon = {
                        Text(
                            text = stringResource(id = if (isApiKeyVisible) R.string.settings_hide else R.string.settings_show),
                            style = typography.bodySmall.copy(color = colors.accentLaserCyan),
                            modifier = Modifier
                                .clickable { isApiKeyVisible = !isApiKeyVisible }
                                .padding(8.dp)
                        )
                    }
                )

                OutlinedButton(
                    onClick = {
                        coroutineScope.launch {
                            isLoadingModels = true
                            fetchError = null
                            when (val res = LlmModelDiscoveryService.fetchModels(editorType, editorBaseUrl, editorApiKey)) {
                                is LlmModelFetchResult.Success -> {
                                    fetchedModels = res.models
                                    if (editorModelId.isBlank() || res.models.none { it.id == editorModelId }) {
                                        editorModelId = res.models.firstOrNull { it.id.contains("flash", ignoreCase = true) }?.id
                                            ?: res.models.firstOrNull()?.id.orEmpty()
                                    }
                                }
                                is LlmModelFetchResult.Error -> {
                                    fetchError = res.message
                                }
                            }
                            isLoadingModels = false
                        }
                    },
                    enabled = !isLoadingModels && (!editorType.requiresApiKey || editorApiKey.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colors.accentLaserCyan.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentLaserCyan)
                ) {
                    if (isLoadingModels) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentPrimary
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(text = stringResource(id = R.string.settings_models_loading), style = typography.bodySmall)
                    } else {
                        Text(text = stringResource(id = R.string.settings_fetch_models_btn), style = typography.titleTechnical)
                    }
                }

                if (fetchError != null) {
                    Text(
                        text = fetchError.orEmpty(),
                        style = typography.bodySmall,
                        color = colors.statusError
                    )
                }

                // Seçili Model (Sadece listeden seçilir, her zaman görünür)
                val selectedDisplayName = fetchedModels.firstOrNull { it.id == editorModelId }?.displayName
                    ?: editorModelId.ifBlank { stringResource(id = R.string.settings_model_unselected) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surfaceSelected)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = OdkanIcons.CheckCircle,
                        contentDescription = null,
                        tint = if (editorModelId.isNotBlank()) colors.accentPrimary else colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(id = R.string.settings_model_selection),
                            style = typography.labelMicro,
                            color = colors.textSecondary
                        )
                        Text(
                            text = selectedDisplayName,
                            style = typography.bodyLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary
                        )
                    }
                }

                if (fetchedModels.isNotEmpty()) {
                    val filteredModels = remember(fetchedModels, modelFilterQuery) {
                        val q = modelFilterQuery.trim().lowercase()
                        if (q.isEmpty()) fetchedModels
                        else fetchedModels.filter {
                            it.id.lowercase().contains(q) || it.displayName.lowercase().contains(q)
                        }
                    }

                    OutlinedTextField(
                        value = modelFilterQuery,
                        onValueChange = { modelFilterQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = stringResource(id = R.string.settings_search_models, filteredModels.size, fetchedModels.size),
                                style = typography.bodySmall
                            )
                        },
                        singleLine = true,
                        textStyle = typography.bodyLarge.copy(color = colors.textPrimary, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfacePrimary,
                            unfocusedContainerColor = colors.bgCanvas,
                            focusedBorderColor = colors.accentPrimary,
                            unfocusedBorderColor = colors.outlineHairline,
                            cursorColor = colors.accentPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filteredModels.forEach { model ->
                            val isSelected = editorModelId == model.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) colors.surfaceSelected else colors.surfaceSubtle)
                                    .clickable { editorModelId = model.id }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = model.displayName,
                                    style = typography.bodySmall.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isSelected) colors.accentPrimary else colors.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = OdkanIcons.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.accentPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (profiles.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { isEditing = false },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(id = R.string.settings_cancel), style = typography.titleTechnical, color = colors.textTitaniumMuted)
                        }
                    }
                    Button(
                        onClick = {
                            val profile = LlmProviderProfile(
                                id = editingId ?: UUID.randomUUID().toString(),
                                profileName = editorName.ifBlank { editorType.localizedDisplayName(appLanguage == "tr") },
                                providerType = editorType,
                                baseUrl = editorBaseUrl.trim(),
                                apiKey = editorApiKey.trim(),
                                modelId = editorModelId.trim()
                            )
                            preferences.upsertProfile(profile, setActive = true)
                            profiles = preferences.getProfiles()
                            activeProfileId = preferences.activeProfileId
                            isEditing = false
                            Toast.makeText(context, context.getString(R.string.settings_profile_saved_toast), Toast.LENGTH_SHORT).show()
                        },
                        enabled = editorBaseUrl.isNotBlank() && editorModelId.isNotBlank() &&
                            (!editorType.requiresApiKey || editorApiKey.isNotBlank()),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentLaserCyan,
                            contentColor = colors.bgOledPure
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(stringResource(id = R.string.settings_save_profile), style = typography.titleTechnical)
                    }
                }
            }
        }

        // 3. Kart: Varsayılan Çalışma Tercihi
        ModernCard(
            title = stringResource(id = R.string.settings_execution_section),
            icon = OdkanIcons.VirtualDisplay
        ) {
            ExecutionOptionRow(
                title = stringResource(id = R.string.mode_virtual_display),
                description = stringResource(id = R.string.mode_virtual_display_desc),
                isSelected = selectedExecutionMode == AgentExecutionMode.VIRTUAL_DISPLAY,
                onClick = {
                    selectedExecutionMode = AgentExecutionMode.VIRTUAL_DISPLAY
                    preferences.executionMode = AgentExecutionMode.VIRTUAL_DISPLAY
                }
            )

            Spacer(modifier = Modifier.height(4.dp))

            ExecutionOptionRow(
                title = stringResource(id = R.string.mode_primary_display),
                description = stringResource(id = R.string.mode_primary_display_desc),
                isSelected = selectedExecutionMode == AgentExecutionMode.PRIMARY_DISPLAY,
                onClick = {
                    selectedExecutionMode = AgentExecutionMode.PRIMARY_DISPLAY
                    preferences.executionMode = AgentExecutionMode.PRIMARY_DISPLAY
                }
            )
        }

        // 4. Kart: Sesli Erişim, Yüzen Balon & Varsayılan Asistan
        ModernCard(
            title = stringResource(id = R.string.settings_voice_title),
            icon = OdkanIcons.AccessibilityTap
        ) {
            val app = context.applicationContext as? com.odkan.android.agent.OdkanApplication
            val voiceManager = app?.orchestrator?.voiceManager
            var voiceTestResult by remember { mutableStateOf<String?>(null) }
            var selectedVoiceName by remember { mutableStateOf(preferences.ttsVoiceName) }
            var ttsPitch by remember { mutableStateOf(preferences.ttsPitch) }
            var ttsSpeechRate by remember { mutableStateOf(preferences.ttsSpeechRate) }
            var showVoicePicker by remember { mutableStateOf(false) }

            // Ses Seçimi Butonu
            OutlinedButton(
                onClick = { showVoicePicker = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, colors.outlineSubtle),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textTitanium)
            ) {
                Text(
                    text = stringResource(
                        id = R.string.settings_tts_voice_btn,
                        selectedVoiceName.ifBlank { stringResource(id = R.string.settings_tts_auto) }
                    ),
                    style = typography.bodySmall
                )
            }

            // Ses Tonu (Pitch) Ayarı
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(id = R.string.settings_tts_pitch_label), style = typography.bodySmall, color = colors.textTitaniumMuted)
                    Text(String.format("%.2fx", ttsPitch), style = typography.telemetryData, color = colors.accentLaserCyan)
                }
                Slider(
                    value = ttsPitch,
                    onValueChange = {
                        ttsPitch = it
                        preferences.ttsPitch = it
                        voiceManager?.applyVoiceSettings(selectedVoiceName, it, ttsSpeechRate)
                    },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentLaserCyan,
                        activeTrackColor = colors.accentLaserCyan
                    )
                )
            }

            // Konuşma Hızı Ayarı
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(id = R.string.settings_tts_rate_label), style = typography.bodySmall, color = colors.textTitaniumMuted)
                    Text(String.format("%.2fx", ttsSpeechRate), style = typography.telemetryData, color = colors.accentLaserCyan)
                }
                Slider(
                    value = ttsSpeechRate,
                    onValueChange = {
                        ttsSpeechRate = it
                        preferences.ttsSpeechRate = it
                        voiceManager?.applyVoiceSettings(selectedVoiceName, ttsPitch, it)
                    },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accentLaserCyan,
                        activeTrackColor = colors.accentLaserCyan
                    )
                )
            }

            if (showVoicePicker) {
                val voices = voiceManager?.getAvailableVoices().orEmpty()
                Dialog(onDismissRequest = { showVoicePicker = false }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceContainerLow)
                            .border(1.dp, colors.outlineSubtle, RoundedCornerShape(16.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(id = R.string.settings_tts_select_voice), style = typography.titleLarge, color = colors.textTitanium)
                        if (voices.isEmpty()) {
                            Text(
                                text = stringResource(id = R.string.settings_tts_voices_empty),
                                style = typography.bodySmall,
                                color = colors.textTitaniumMuted
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(300.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                voices.forEach { v ->
                                    val isChosen = selectedVoiceName == v.name
                                    Text(
                                        text = v.label,
                                        style = typography.bodyLarge.copy(
                                            fontSize = 14.sp,
                                            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Normal
                                        ),
                                        color = if (isChosen) colors.accentLaserCyan else colors.textTitanium,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isChosen) colors.accentLaserCyan.copy(alpha = 0.14f) else colors.surfaceContainerLowest)
                                            .clickable {
                                                selectedVoiceName = v.name
                                                preferences.ttsVoiceName = v.name
                                                voiceManager?.applyVoiceSettings(v.name, ttsPitch, ttsSpeechRate)
                                                showVoicePicker = false
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { showVoicePicker = false },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(id = R.string.settings_cancel), style = typography.titleTechnical, color = colors.textTitaniumMuted)
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    voiceTestResult = voiceManager?.runDiagnosticTest()
                        ?: context.getString(R.string.settings_tts_unavailable)
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, colors.statusVirtualDisplay.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.statusVirtualDisplay)
            ) {
                Text(stringResource(id = R.string.settings_tts_test_speaker), style = typography.titleTechnical)
            }

            if (voiceTestResult != null) {
                Text(
                    text = voiceTestResult.orEmpty(),
                    style = typography.bodySmall,
                    color = colors.textTitanium
                )
            }

            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {
                        context.startActivity(
                            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, colors.accentLaserCyan.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentLaserCyan)
            ) {
                Text(stringResource(id = R.string.settings_default_assist_home_btn), style = typography.titleTechnical)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.settings_floating_mic_title),
                        style = typography.titleLarge.copy(fontSize = 14.sp),
                        color = colors.textTitanium
                    )
                    Text(
                        text = stringResource(id = R.string.settings_floating_mic_desc),
                        style = typography.bodySmall,
                        color = colors.textTitaniumMuted
                    )
                }
                Switch(
                    checked = floatingMicEnabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            if (PermissionUtils.isOverlayPermissionGranted(context)) {
                                floatingMicEnabled = true
                                preferences.floatingMicEnabled = true
                                if (isAgentEnabled) {
                                    ContextCompat.startForegroundService(context, Intent(context, FloatingMicOverlayService::class.java))
                                }
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_overlay_permission_needed),
                                    Toast.LENGTH_SHORT
                                ).show()
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        } else {
                            floatingMicEnabled = false
                            preferences.floatingMicEnabled = false
                            context.stopService(Intent(context, FloatingMicOverlayService::class.java))
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgOledPure, checkedTrackColor = colors.accentLaserCyan)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.settings_wake_word_title),
                        style = typography.titleLarge.copy(fontSize = 14.sp),
                        color = colors.textTitanium
                    )
                    Text(
                        text = stringResource(id = R.string.settings_wake_word_desc),
                        style = typography.bodySmall,
                        color = colors.textTitaniumMuted
                    )
                }
                Switch(
                    checked = wakeWordEnabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (!hasMic) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                return@Switch
                            }
                            if (!isVoskModelReady) {
                                Toast.makeText(context, context.getString(R.string.notif_wake_model_missing), Toast.LENGTH_SHORT).show()
                                return@Switch
                            }
                            wakeWordEnabled = true
                            preferences.wakeWordEnabled = true
                            if (isAgentEnabled) {
                                ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
                            }
                        } else {
                            wakeWordEnabled = false
                            preferences.wakeWordEnabled = false
                            context.stopService(Intent(context, WakeWordService::class.java))
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.bgOledPure, checkedTrackColor = colors.accentLaserCyan)
                )
            }

            OutlinedTextField(
                value = wakeWordPhrase,
                onValueChange = {
                    wakeWordPhrase = it
                    preferences.wakeWordPhrase = it
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(id = R.string.settings_wake_phrase_label), style = typography.bodySmall) },
                singleLine = true,
                textStyle = typography.bodyLarge.copy(color = colors.textTitanium, fontSize = 14.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerLow,
                    unfocusedContainerColor = colors.surfaceContainerLowest,
                    focusedBorderColor = colors.accentLaserCyan,
                    unfocusedBorderColor = colors.outlineSubtle,
                    cursorColor = colors.accentLaserCyan
                ),
                shape = RoundedCornerShape(10.dp)
            )

            OutlinedTextField(
                value = wakeWordGreeting,
                onValueChange = {
                    wakeWordGreeting = it
                    preferences.wakeWordGreeting = it
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(id = R.string.settings_wake_greeting_label), style = typography.bodySmall) },
                singleLine = true,
                textStyle = typography.bodyLarge.copy(color = colors.textTitanium, fontSize = 14.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerLow,
                    unfocusedContainerColor = colors.surfaceContainerLowest,
                    focusedBorderColor = colors.accentLaserCyan,
                    unfocusedBorderColor = colors.outlineSubtle,
                    cursorColor = colors.accentLaserCyan
                ),
                shape = RoundedCornerShape(10.dp)
            )

            if (!isVoskModelReady) {
                OutlinedButton(
                    onClick = {
                        coroutineScope.launch {
                            isDownloadingVosk = true
                            downloadProgress = 0
                            val res = VoskModelManager.downloadAndExtractModel(context, appLanguage) { pct ->
                                downloadProgress = pct
                            }
                            isDownloadingVosk = false
                            if (res.isSuccess) {
                                isVoskModelReady = true
                                Toast.makeText(context, context.getString(R.string.settings_vosk_ready), Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "${res.exceptionOrNull()?.localizedMessage}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = !isDownloadingVosk,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentPrimary)
                ) {
                    Text(
                        text = if (isDownloadingVosk) {
                            stringResource(id = R.string.settings_vosk_downloading, downloadProgress)
                        } else {
                            stringResource(id = R.string.settings_vosk_download)
                        },
                        style = typography.titleTechnical
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = OdkanIcons.CheckCircle,
                        contentDescription = null,
                        tint = colors.statusReady,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(id = R.string.settings_vosk_ready),
                        style = typography.bodySmall,
                        color = colors.statusReady
                    )
                }
            }
        }

        // 4. Kart: Token Kullanımı ve Limit
        var dailyTokenLimitInput by remember { mutableStateOf(preferences.dailyTokenLimit.toString()) }
        var tokenWarningEnabled by remember { mutableStateOf(preferences.tokenLimitWarningEnabled) }

        ModernCard(
            title = stringResource(id = R.string.settings_token_title),
            icon = OdkanIcons.Settings
        ) {
            Text(
                text = stringResource(
                    id = R.string.settings_token_usage,
                    preferences.dailyTokenCount,
                    preferences.dailyRequestCount,
                    preferences.monthlyTokenCount
                ),
                style = typography.bodySmall,
                color = colors.textSecondary
            )

            OutlinedTextField(
                value = dailyTokenLimitInput,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }
                    dailyTokenLimitInput = digits
                    preferences.dailyTokenLimit = digits.toLongOrNull() ?: 0L
                },
                label = { Text(stringResource(id = R.string.settings_token_limit_label), style = typography.bodySmall) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accentPrimary,
                    unfocusedBorderColor = colors.outlineSubtle,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    cursorColor = colors.accentPrimary
                ),
                shape = RoundedCornerShape(10.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(id = R.string.settings_token_warning_toggle),
                    style = typography.bodySmall,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = tokenWarningEnabled,
                    onCheckedChange = { checked ->
                        tokenWarningEnabled = checked
                        preferences.tokenLimitWarningEnabled = checked
                    }
                )
            }
        }

        // 5. Kart: Ayarları Yedekle & Geri Yükle
        ModernCard(
            title = stringResource(id = R.string.settings_backup_title),
            icon = OdkanIcons.Copy
        ) {
            Text(
                text = stringResource(id = R.string.settings_backup_desc),
                style = typography.bodySmall,
                color = colors.textSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { exportBackupLauncher.launch("odkan_backup.json") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_export_btn),
                        style = typography.titleTechnical,
                        color = colors.accentPrimary
                    )
                }
                Button(
                    onClick = { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPrimary,
                        contentColor = colors.onAccentPrimary
                    )
                ) {
                    Text(
                        text = stringResource(id = R.string.settings_import_btn),
                        style = typography.titleTechnical
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (granted) colors.statusReadyBg else colors.surfaceSubtle)
            .clickable(enabled = !granted) {
                try { onGrant() } catch (_: Exception) {}
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) OdkanIcons.CheckCircle else OdkanIcons.Warning,
            contentDescription = null,
            tint = if (granted) colors.statusReady else colors.statusAttention,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = typography.titleLarge.copy(fontSize = 14.sp),
                color = colors.textPrimary
            )
            Text(
                text = description,
                style = typography.bodySmall,
                color = colors.textSecondary
            )
        }
        if (!granted) {
            Text(
                text = stringResource(id = R.string.perm_grant_btn),
                style = typography.labelMicro.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accentPrimary
            )
        }
    }
}

@Composable
fun ModernCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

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
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accentPrimary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = typography.titleLarge,
                color = colors.textPrimary
            )
        }

        content()
    }
}

@Composable
fun ExecutionOptionRow(
    title: String,
    description: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) colors.surfaceSelected else colors.surfaceSubtle)
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        RadioButton(
            selected = isSelected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = colors.accentLaserCyan,
                unselectedColor = colors.outlineSubtle
            )
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = typography.titleLarge.copy(fontSize = 14.sp),
                color = colors.textTitanium
            )
            Text(
                text = description,
                style = typography.bodySmall,
                color = colors.textTitaniumMuted
            )
        }
    }
}
