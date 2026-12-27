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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

                    val activeColor = when {
                        isListening -> Color(0xFF22C55E) // Parlak Yeşil (Dinliyor)
                        telemetry.state == AgentTelemetryState.REASONING -> Color(0xFF3B82F6) // Mavi (Düşünüyor)
                        telemetry.state == AgentTelemetryState.VIRTUAL_DISPLAY_ACTIVE -> Color(0xFFA855F7) // Mor (İcra Ediyor)
                        telemetry.state == AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED -> colors.statusHumanRequired // Sarı
                        telemetry.state == AgentTelemetryState.ERROR_SELF_HEALING -> colors.statusErrorSelfHealing // Kırmızı
                        else -> colors.accentLaserCyan // Hazır
                    }
                    val bgColor = if (telemetry.state == AgentTelemetryState.STANDBY && !isListening) {
                        colors.surfaceContainerLow.copy(alpha = 0.94f)
                    } else {
                        activeColor.copy(alpha = 0.28f)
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
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Odkan Sesli Komut",
                            tint = activeColor,
                            modifier = Modifier.size(26.dp)
                        )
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
