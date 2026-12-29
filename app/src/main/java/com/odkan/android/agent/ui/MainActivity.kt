package com.odkan.android.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.odkan.android.agent.OdkanApplication
import com.odkan.android.agent.R
import com.odkan.android.agent.designsystem.OdkanIcons
import com.odkan.android.agent.designsystem.OdkanTheme
import com.odkan.android.agent.runtime.audio.VoskModelManager
import com.odkan.android.agent.runtime.audio.WakeWordService
import com.odkan.android.agent.runtime.display.MediaProjectionCapturer
import com.odkan.android.agent.runtime.overlay.FloatingMicOverlayService
import com.odkan.android.agent.runtime.privileged.PermissionUtils
import com.odkan.android.agent.settings.AgentPreferences

enum class AppScreen {
    DASHBOARD,
    LOGS,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_START_VOICE = "START_VOICE"
        const val EXTRA_SPEAK_GREETING = "SPEAK_GREETING"
        const val EXTRA_REQUEST_SCREEN_CAPTURE = "REQUEST_SCREEN_CAPTURE"
    }

    private var voiceTriggerState = mutableStateOf(0)
    private var speakGreetingOnTrigger = mutableStateOf(false)

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        MediaProjectionCapturer.onConsentResult(this, result.resultCode, result.data)
    }

    private val startupPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        restoreBackgroundServicesIfEnabled(AgentPreferences(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as OdkanApplication
        val preferences = AgentPreferences(this)

        requestInitialRuntimePermissions()
        handleAssistOrVoiceIntent(intent)
        restoreBackgroundServicesIfEnabled(preferences)

        setContent {
            val appLanguage by AgentPreferences.appLanguageFlow.collectAsState()
            val localizedContext = remember(appLanguage) {
                AgentPreferences.localizedContext(this@MainActivity, appLanguage)
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                key(appLanguage) {
                    OdkanTheme {
                val colors = OdkanTheme.colors
                val typography = OdkanTheme.typography
                var currentScreen by remember { mutableStateOf(AppScreen.DASHBOARD) }
                val voiceTriggerCounter by voiceTriggerState
                val shouldSpeakGreeting by speakGreetingOnTrigger

                BackHandler(enabled = currentScreen != AppScreen.DASHBOARD) {
                    currentScreen = AppScreen.DASHBOARD
                }

                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.accentPrimary,
                    selectedTextColor = colors.accentPrimary,
                    indicatorColor = colors.surfaceSelected,
                    unselectedIconColor = colors.textSecondary,
                    unselectedTextColor = colors.textSecondary
                )

                Scaffold(
                    containerColor = colors.bgCanvas,
                    bottomBar = {
                        Column {
                            HorizontalDivider(thickness = 1.dp, color = colors.outlineHairline)
                            NavigationBar(
                                containerColor = colors.surfacePrimary,
                                contentColor = colors.textPrimary,
                                tonalElevation = 0.dp
                            ) {
                                NavigationBarItem(
                                    selected = currentScreen == AppScreen.DASHBOARD,
                                    onClick = { currentScreen = AppScreen.DASHBOARD },
                                    icon = {
                                        Icon(
                                            imageVector = OdkanIcons.Assistant,
                                            contentDescription = stringResource(id = R.string.nav_panel)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(id = R.string.nav_panel),
                                            style = typography.labelMicro
                                        )
                                    },
                                    colors = navColors
                                )

                                NavigationBarItem(
                                    selected = currentScreen == AppScreen.LOGS,
                                    onClick = { currentScreen = AppScreen.LOGS },
                                    icon = {
                                        Icon(
                                            imageVector = OdkanIcons.Activities,
                                            contentDescription = stringResource(id = R.string.nav_logs)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(id = R.string.nav_logs),
                                            style = typography.labelMicro
                                        )
                                    },
                                    colors = navColors
                                )

                                NavigationBarItem(
                                    selected = currentScreen == AppScreen.SETTINGS,
                                    onClick = { currentScreen = AppScreen.SETTINGS },
                                    icon = {
                                        Icon(
                                            imageVector = OdkanIcons.Settings,
                                            contentDescription = stringResource(id = R.string.nav_settings)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(id = R.string.nav_settings),
                                            style = typography.labelMicro
                                        )
                                    },
                                    colors = navColors
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (currentScreen) {
                            AppScreen.DASHBOARD -> {
                                DashboardScreen(
                                    orchestrator = app.orchestrator,
                                    preferences = preferences,
                                    voiceTriggerCounter = voiceTriggerCounter,
                                    speakGreetingOnTrigger = shouldSpeakGreeting,
                                    onOpenSettings = { currentScreen = AppScreen.SETTINGS },
                                    onOpenAccessibilitySettings = {
                                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    },
                                    onOpenOverlaySettings = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            startActivity(
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:$packageName")
                                                )
                                            )
                                        }
                                    }
                                )
                            }
                            AppScreen.LOGS -> {
                                LogsScreen()
                            }
                            AppScreen.SETTINGS -> {
                                SettingsScreen(
                                    preferences = preferences,
                                    orchestrator = app.orchestrator,
                                    onNavigateBack = { currentScreen = AppScreen.DASHBOARD }
                                )
                            }
                        }
                    }
                }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAssistOrVoiceIntent(intent)
    }

    private fun handleAssistOrVoiceIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_SCREEN_CAPTURE, false) == true) {
            screenCaptureLauncher.launch(MediaProjectionCapturer.createConsentIntent(this))
            return
        }
        if (!AgentPreferences(this).isAgentEnabled) return
        val isAssist = intent?.action == Intent.ACTION_ASSIST
        val isVoiceExtra = intent?.getBooleanExtra(EXTRA_START_VOICE, false) == true
        if (isAssist || isVoiceExtra) {
            speakGreetingOnTrigger.value = intent?.getBooleanExtra(EXTRA_SPEAK_GREETING, false) == true
            voiceTriggerState.value += 1
        }
    }

    private fun requestInitialRuntimePermissions() {
        val candidates = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            candidates.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val needed = candidates.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            startupPermissionsLauncher.launch(needed.toTypedArray())
        }
    }

    private fun restoreBackgroundServicesIfEnabled(preferences: AgentPreferences) {
        if (!preferences.isAgentEnabled) return
        if (preferences.floatingMicEnabled && PermissionUtils.isOverlayPermissionGranted(this)) {
            ContextCompat.startForegroundService(this, Intent(this, FloatingMicOverlayService::class.java))
        }
        val hasMicPerm = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (preferences.wakeWordEnabled && hasMicPerm && VoskModelManager.isModelReady(this)) {
            ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
        }
    }
}
