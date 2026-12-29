package com.odkan.android.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.odkan.android.agent.R
import com.odkan.android.agent.designsystem.OdkanIcons
import com.odkan.android.agent.designsystem.OdkanTheme
import com.odkan.android.agent.engine.AgentLogger
import com.odkan.android.agent.engine.LogCategory
import com.odkan.android.agent.runtime.audio.WakeWordService
import kotlinx.coroutines.delay

@Composable
fun VoiceListenDialog(
    promptText: String,
    appLanguage: String,
    onResult: (String) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    val sttLang = if (appLanguage == "tr") "tr-TR" else "en-US"
    val langBadge = stringResource(
        id = if (appLanguage == "tr") R.string.voice_lang_badge_tr else R.string.voice_lang_badge_en
    )

    var attemptToken by remember { mutableStateOf(0) }
    var partialText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var rmsLevel by remember { mutableStateOf(0f) }
    var isReady by remember { mutableStateOf(false) }
    var activeRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            WakeWordService.setExternalUserSpeaking(false)
            try {
                activeRecognizer?.destroy()
            } catch (_: Exception) {}
            activeRecognizer = null
        }
    }

    LaunchedEffect(attemptToken, sttLang) {
        errorText = null
        partialText = ""
        rmsLevel = 0f
        isReady = false

        try {
            activeRecognizer?.destroy()
        } catch (_: Exception) {}
        activeRecognizer = null

        val hasMicPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) {
            errorText = context.getString(R.string.settings_mic_permission_needed)
            return@LaunchedEffect
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            errorText = context.getString(R.string.voice_err_unavailable)
            return@LaunchedEffect
        }

        val wakeWasRunning = WakeWordService.isRunning()
        WakeWordService.pauseForExternalMic()
        if (wakeWasRunning) {
            // Vosk AudioRecord kapatılırken Android 9 AudioFlinger kilidini bırakması için kısa güvenli bekleme
            delay(220L)
        }

        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        activeRecognizer = sr
        var lastSpeechMs = 0L

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isReady = true
            }

            override fun onBeginningOfSpeech() {
                lastSpeechMs = System.currentTimeMillis()
                WakeWordService.setExternalUserSpeaking(true)
            }

            override fun onRmsChanged(rmsdB: Float) {
                rmsLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                val now = System.currentTimeMillis()
                if (rmsdB > 2.2f) {
                    lastSpeechMs = now
                    WakeWordService.setExternalUserSpeaking(true)
                } else if (now - lastSpeechMs > 380L) {
                    WakeWordService.setExternalUserSpeaking(false)
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                rmsLevel = 0f
                WakeWordService.setExternalUserSpeaking(false)
            }

            override fun onError(error: Int) {
                rmsLevel = 0f
                isReady = false
                WakeWordService.setExternalUserSpeaking(false)
                try {
                    sr.destroy()
                } catch (_: Exception) {}
                if (activeRecognizer === sr) activeRecognizer = null

                val mapped = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> context.getString(R.string.voice_err_audio)
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> context.getString(R.string.voice_err_no_match)
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> context.getString(R.string.voice_err_network)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> context.getString(R.string.voice_err_busy)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> context.getString(R.string.settings_mic_permission_needed)
                    else -> context.getString(R.string.voice_err_generic, error)
                }
                AgentLogger.log(
                    category = LogCategory.ERROR,
                    title = if (appLanguage == "tr") "Ses tanıma hatası ($error)" else "Speech recognition error ($error)",
                    detail = mapped
                )
                errorText = mapped
            }

            override fun onResults(results: Bundle?) {
                rmsLevel = 0f
                WakeWordService.setExternalUserSpeaking(false)
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                try {
                    sr.destroy()
                } catch (_: Exception) {}
                if (activeRecognizer === sr) activeRecognizer = null

                if (text.isBlank()) {
                    errorText = context.getString(R.string.voice_err_no_match)
                } else {
                    onResult(text)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    partialText = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttLang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, sttLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            sr.startListening(intent)
        } catch (e: Exception) {
            errorText = e.localizedMessage ?: context.getString(R.string.voice_err_unavailable)
        }
    }

    val animatedScale by animateFloatAsState(
        targetValue = if (errorText == null) 1f + (rmsLevel * 0.28f) else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "MicPulse"
    )
    val accent = if (errorText != null) colors.statusError else colors.accentPrimary
    val accentBg = if (errorText != null) colors.statusErrorBg else colors.surfaceSelected

    Dialog(
        onDismissRequest = {
            WakeWordService.setExternalUserSpeaking(false)
            onCancel()
        }
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, colors.outlineHairline, RoundedCornerShape(24.dp)),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfacePrimary,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(id = R.string.app_name),
                    style = typography.titleLarge,
                    color = colors.textSecondary
                )

                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .scale(animatedScale)
                        .clip(CircleShape)
                        .background(accentBg)
                        .border(2.5.dp, accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = OdkanIcons.Voice,
                        contentDescription = promptText,
                        tint = accent,
                        modifier = Modifier.size(34.dp)
                    )
                }

                val statusLine = when {
                    errorText != null -> errorText.orEmpty()
                    partialText.isNotBlank() -> "\"$partialText…\""
                    isReady -> promptText
                    else -> stringResource(id = R.string.voice_listening)
                }

                Text(
                    text = statusLine,
                    style = typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = if (errorText != null) colors.statusError else colors.textPrimary,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = langBadge,
                    style = typography.labelMicro,
                    color = colors.textTertiary,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            WakeWordService.setExternalUserSpeaking(false)
                            onCancel()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.settings_cancel),
                            style = typography.titleTechnical,
                            color = colors.textSecondary
                        )
                    }

                    if (errorText != null) {
                        Button(
                            onClick = { attemptToken += 1 },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPrimary,
                                contentColor = colors.onAccentPrimary
                            )
                        ) {
                            Text(
                                text = stringResource(id = R.string.voice_retry),
                                style = typography.titleTechnical
                            )
                        }
                    }
                }
            }
        }
    }
}
