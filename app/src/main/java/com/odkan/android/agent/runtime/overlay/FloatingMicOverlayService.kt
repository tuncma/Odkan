package com.odkan.android.agent.runtime.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.odkan.android.agent.OdkanApplication
import com.odkan.android.agent.R
import com.odkan.android.agent.designsystem.AgentTelemetryState
import com.odkan.android.agent.designsystem.OdkanTheme
import com.odkan.android.agent.runtime.audio.WakeWordService
import com.odkan.android.agent.ui.MainActivity
import kotlin.math.roundToInt

/**
 * Her işlem durumuna göre dinamik renk değiştiren yüzen mikrofon balonu:
 * - Yeşil: Dinliyor / Uyandı
 * - Mavi: Düşünüyor (LLM)
 * - Mor: Ekranda işlem yapıyor
 * - Sarı: Onay / Cevap bekliyor
 * - Kırmızı: Hata
 * - Camgöbeği: Beklemede / Hazır
 */
class FloatingMicOverlayService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var overlayLayoutParams: WindowManager.LayoutParams? = null

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(Bundle())
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        startForegroundNotification()
        showBubble()
    }

    private fun startForegroundNotification() {
        val prefs = com.odkan.android.agent.settings.AgentPreferences(this)
        val lCtx = com.odkan.android.agent.settings.AgentPreferences.localizedContext(this, prefs.appLanguage)
        val channelId = "odkan_floating_mic"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                lCtx.getString(R.string.notif_floating_title),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(lCtx.getString(R.string.app_name))
            .setContentText(lCtx.getString(R.string.notif_floating_desc))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        startForeground(1002, notification)
    }

    private fun showBubble() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val app = application as OdkanApplication

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 420
        }
        overlayLayoutParams = params

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@FloatingMicOverlayService)
            setViewTreeViewModelStoreOwner(this@FloatingMicOverlayService)
            setViewTreeSavedStateRegistryOwner(this@FloatingMicOverlayService)

            setContent {
                OdkanTheme {
                    val colors = OdkanTheme.colors
                    val telemetry by app.orchestrator.telemetry.collectAsState()
                    val isListening by WakeWordService.isListeningForCommand.collectAsState()
                    val isUserSpeaking by WakeWordService.isUserSpeaking.collectAsState()
                    val isSpeaking by app.orchestrator.voiceManager.isSpeaking.collectAsState()
                    val isThinking = !isSpeaking && !isListening && (
                        telemetry.state == AgentTelemetryState.REASONING ||
                            telemetry.state == AgentTelemetryState.VIRTUAL_DISPLAY_ACTIVE
                        )

                    val activeColor = when {
                        isListening -> Color(0xFF22C55E) // Parlak Yeşil (Dinliyor)
                        isSpeaking -> Color(0xFF06B6D4) // Canlı Camgöbeği (AI Konuşuyor)
                        telemetry.state == AgentTelemetryState.REASONING -> Color(0xFF3B82F6) // Mavi (Düşünüyor)
                        telemetry.state == AgentTelemetryState.VIRTUAL_DISPLAY_ACTIVE -> Color(0xFFA855F7) // Mor (İcra Ediyor)
                        telemetry.state == AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED -> colors.statusHumanRequired // Sarı
                        telemetry.state == AgentTelemetryState.ERROR_SELF_HEALING -> colors.statusErrorSelfHealing // Kırmızı
                        else -> colors.accentLaserCyan // Hazır
                    }
                    val bgColor = if (telemetry.state == AgentTelemetryState.STANDBY && !isListening && !isSpeaking) {
                        colors.surfaceContainerLow.copy(alpha = 0.94f)
                    } else {
                        activeColor.copy(alpha = 0.28f)
                    }

                    Box(
                        modifier = Modifier.size(64.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSpeaking || isThinking || (isListening && isUserSpeaking)) {
                            SpeakingPulseRing(color = activeColor)
                        }

                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(bgColor)
                                .border(2.5.dp, activeColor, CircleShape)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val lp = overlayLayoutParams ?: return@detectDragGestures
                                        lp.x -= dragAmount.x.roundToInt()
                                        lp.y += dragAmount.y.roundToInt()
                                        try {
                                            windowManager?.updateViewLayout(this@apply, lp)
                                        } catch (_: Exception) {}
                                    }
                                }
                                .clickable {
                                    val intent = Intent(this@FloatingMicOverlayService, MainActivity::class.java).apply {
                                        addFlags(
                                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                                        )
                                        putExtra(MainActivity.EXTRA_START_VOICE, true)
                                    }
                                    startActivity(intent)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isSpeaking -> SpeakingSoundWave(color = activeColor)
                                isThinking -> ThinkingBrainIcon(color = activeColor)
                                isListening && isUserSpeaking -> UserSpeakingMicIcon(color = activeColor)
                                else -> Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = getString(R.string.cd_floating_mic_idle),
                                    tint = activeColor,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        try {
            windowManager?.addView(composeView, params)
            overlayView = composeView
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()

        overlayView?.let { view ->
            try {
                view.disposeComposition()
                windowManager?.removeView(view)
            } catch (_: Exception) {}
        }
        overlayView = null
        super.onDestroy()
    }
}

@Composable
private fun SpeakingPulseRing(color: Color) {
    val transition = rememberInfiniteTransition(label = "speaking_pulse")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_progress"
    )
    Box(
        modifier = Modifier
            .size(54.dp)
            .scale(1f + progress * 0.18f)
            .border(
                width = 2.dp,
                color = color.copy(alpha = (1f - progress) * 0.65f),
                shape = CircleShape
            )
    )
}

@Composable
private fun UserSpeakingMicIcon(color: Color) {
    val transition = rememberInfiniteTransition(label = "user_speaking_mic")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 280, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mic_jitter"
    )
    val dx = (kotlin.math.sin(phase.toDouble()) * 1.6).dp
    val scale = 1.06f + (kotlin.math.cos(phase.toDouble()).toFloat() * 0.08f)
    Icon(
        imageVector = Icons.Default.Mic,
        contentDescription = androidx.compose.ui.res.stringResource(id = R.string.cd_floating_mic_speaking),
        tint = color,
        modifier = Modifier
            .size(26.dp)
            .offset(x = dx)
            .scale(scale)
    )
}

@Composable
private fun ThinkingBrainIcon(color: Color) {
    val transition = rememberInfiniteTransition(label = "ai_thinking_brain")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "brain_pulse"
    )
    val tilt = (kotlin.math.sin(phase.toDouble()) * 5.0).toFloat()
    val scale = 1.0f + (kotlin.math.sin((phase * 2f).toDouble()).toFloat() * 0.08f)
    Icon(
        imageVector = Icons.Rounded.Psychology,
        contentDescription = androidx.compose.ui.res.stringResource(id = R.string.cd_floating_mic_thinking),
        tint = color,
        modifier = Modifier
            .size(28.dp)
            .rotate(tilt)
            .scale(scale)
    )
}

@Composable
private fun SpeakingSoundWave(color: Color) {
    val transition = rememberInfiniteTransition(label = "speaking_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val offsets = listOf(0f, 1.1f, 2.2f, 1.4f, 0.5f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        offsets.forEach { offset ->
            val wave = ((kotlin.math.sin((phase + offset).toDouble()) + 1.0) / 2.0).toFloat()
            val barHeight = 8.dp + (16.dp * wave)
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(barHeight)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        }
    }
}
