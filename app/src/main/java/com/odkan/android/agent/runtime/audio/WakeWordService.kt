package com.odkan.android.agent.runtime.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.odkan.android.agent.OdkanApplication
import com.odkan.android.agent.R
import com.odkan.android.agent.engine.AgentLogger
import com.odkan.android.agent.engine.LogCategory
import com.odkan.android.agent.settings.AgentPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.util.Locale

/**
 * Offline Vosk motoruyla özel çağrı ismini dinleyen ve tetiklendiğinde
 * MainActivity'yi ön plana çıkarmadan tamamen arka planda (headless SpeechRecognizer)
 * sesli komut + onay alıp görevi başlatan servis.
 */
class WakeWordService : Service(), RecognitionListener {

    companion object {
        private var activeInstance: WakeWordService? = null

        private val _isListeningForCommand = MutableStateFlow(false)
        val isListeningForCommand: StateFlow<Boolean> = _isListeningForCommand.asStateFlow()

        private val _isUserSpeaking = MutableStateFlow(false)
        val isUserSpeaking: StateFlow<Boolean> = _isUserSpeaking.asStateFlow()

        fun isRunning(): Boolean = activeInstance != null

        fun setExternalUserSpeaking(speaking: Boolean) {
            _isUserSpeaking.value = speaking
        }

        fun pauseForExternalMic() {
            activeInstance?.let { svc ->
                svc.restartJob?.cancel()
                svc.restartJob = null
                svc.isCooldown = true
                svc.releaseMicOnly()
            }
            _isUserSpeaking.value = false
            _isListeningForCommand.value = true
        }

        fun resumeAfterExternalMic() {
            _isUserSpeaking.value = false
            _isListeningForCommand.value = false
            activeInstance?.restartMicListener()
        }

        suspend fun captureBackgroundAnswer(timeoutMs: Long = 9000L): String? {
            val svc = activeInstance ?: return null
            _isListeningForCommand.value = true
            svc.releaseMicOnly()
            return try {
                svc.listenOnceHeadless(timeoutMs = timeoutMs, minLengthMs = 1200L, silenceMs = 1100L)
            } finally {
                _isUserSpeaking.value = false
                _isListeningForCommand.value = false
                svc.restartMicListener()
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var restartJob: kotlinx.coroutines.Job? = null
    private lateinit var preferences: AgentPreferences

    @Volatile
    private var isCooldown: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        preferences = AgentPreferences(this)
        if (!preferences.isAgentEnabled) {
            stopSelf()
            return
        }
        startForegroundNotification()
        initVoskEngine()
    }

    private fun startForegroundNotification() {
        val lCtx = AgentPreferences.localizedContext(this, preferences.appLanguage)
        val channelId = "odkan_wake_word"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                lCtx.getString(R.string.notif_wake_title),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val wakePhrase = preferences.wakeWordPhrase
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(lCtx.getString(R.string.app_name))
            .setContentText(lCtx.getString(R.string.notif_wake_listening, wakePhrase))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        startForeground(1003, notification)
    }

    private fun initVoskEngine() {
        val lang = preferences.appLanguage
        if (!VoskModelManager.isModelReady(this, lang)) {
            val lCtx = AgentPreferences.localizedContext(this, lang)
            AgentLogger.log(
                LogCategory.ERROR,
                lCtx.getString(R.string.notif_wake_error_title),
                lCtx.getString(R.string.notif_wake_model_missing)
            )
            stopSelf()
            return
        }

        scope.launch {
            try {
                val modelPath = VoskModelManager.getModelDir(this@WakeWordService, lang).absolutePath
                model = Model(modelPath)
                startMicListenerInternal()

                val isTr = lang == "tr"
                AgentLogger.log(
                    LogCategory.SESSION,
                    if (isTr) "Sesli Uyandırma Aktif" else "Wake-Word Active",
                    if (isTr) "Dinlenen isim: \"${preferences.wakeWordPhrase}\"" else "Listening for: \"${preferences.wakeWordPhrase}\""
                )
            } catch (e: Exception) {
                val isTr = preferences.appLanguage == "tr"
                AgentLogger.log(
                    LogCategory.ERROR,
                    if (isTr) "WakeWord motor hatası" else "WakeWord engine error",
                    e.localizedMessage ?: e.javaClass.simpleName
                )
                stopSelf()
            }
        }
    }

    @Synchronized
    private fun startMicListenerInternal(): Boolean {
        val loadedModel = model ?: return false
        if (speechService != null) return true
        return try {
            val recognizer = Recognizer(loadedModel, 16000.0f)
            val service = SpeechService(recognizer, 16000.0f)
            speechService = service
            service.startListening(this)
            true
        } catch (e: Exception) {
            val isTr = preferences.appLanguage == "tr"
            AgentLogger.log(
                LogCategory.ERROR,
                if (isTr) "WakeWord mikrofon başlatılamadı" else "WakeWord mic start failed",
                e.localizedMessage ?: ""
            )
            false
        }
    }

    @Synchronized
    private fun releaseMicOnly() {
        try {
            speechService?.stop()
            speechService?.shutdown()
        } catch (_: Exception) {}
        speechService = null
    }

    private fun restartMicListener() {
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(650)
            if (_isListeningForCommand.value) return@launch
            isCooldown = false
            for (attempt in 1..3) {
                if (_isListeningForCommand.value || isCooldown) return@launch
                if (startMicListenerInternal()) {
                    val isTr = preferences.appLanguage == "tr"
                    AgentLogger.log(
                        LogCategory.SESSION,
                        if (isTr) "Sesli Uyandırma Tekrar Hazır" else "Wake-Word Ready Again",
                        preferences.wakeWordPhrase
                    )
                    return@launch
                }
                delay(800L * attempt)
            }
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        checkHypothesis(hypothesis, "partial")
    }

    override fun onResult(hypothesis: String?) {
        checkHypothesis(hypothesis, "text")
    }

    override fun onFinalResult(hypothesis: String?) {
        checkHypothesis(hypothesis, "text")
    }

    override fun onError(exception: Exception?) {
        val isTr = preferences.appLanguage == "tr"
        AgentLogger.log(
            LogCategory.ERROR,
            if (isTr) "WakeWord dinleme hatası" else "WakeWord listen error",
            exception?.localizedMessage ?: ""
        )
        if (!isCooldown) {
            restartMicListener()
        }
    }

    override fun onTimeout() {
        if (!isCooldown) {
            restartMicListener()
        }
    }

    private fun normalizeTurkish(input: String): String {
        return input.lowercase(Locale("tr"))
            .replace('ö', 'o')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ğ', 'g')
            .replace('ı', 'i')
            .replace('ç', 'c')
            .replace("\\s+".toRegex(), "")
    }

    private fun normalizeWords(input: String): List<String> {
        return input.lowercase(Locale("tr"))
            .replace('ö', 'o')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ğ', 'g')
            .replace('ı', 'i')
            .replace('ç', 'c')
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }
    }

    private fun checkHypothesis(rawJson: String?, key: String) {
        if (rawJson.isNullOrBlank()) return
        val text = try {
            JSONObject(rawJson).optString(key)
        } catch (_: Exception) {
            ""
        }
        if (text.isBlank()) return

        if (!preferences.isAgentEnabled || !preferences.wakeWordEnabled) return

        // 1. Görev aktifken sesli acil durdurma ("dur", "durdur", "iptal", "vazgeç", "stop", "cancel")
        // Kendi TTS sesimiz hoparlörden çalarken ("What would you like to cancel?" vb.) yankıyı yakalamayı engelle
        val app = application as? OdkanApplication
        if (app?.orchestrator?.isRunning() == true && app.orchestrator.voiceManager.isSpeaking.value != true) {
            val words = normalizeWords(text)
            val cancelWords = setOf("dur", "durdur", "iptal", "vazgec", "stop", "cancel", "abort")
            if (words.any { it in cancelWords }) {
                AgentLogger.log(LogCategory.SESSION, "Voice cancel detected", text)
                app.orchestrator.shutdown()
                val stoppedMsg = if (preferences.appLanguage == "tr") "İşlem durduruldu." else "Action stopped."
                app.orchestrator.voiceManager.speak(stoppedMsg, flush = true)
                return
            }
        }

        if (isCooldown) return
        val normText = normalizeTurkish(text)
        val normWake = normalizeTurkish(preferences.wakeWordPhrase)
        if (normWake.isNotEmpty() && normText.contains(normWake)) {
            triggerBackgroundVoiceFlow()
        }
    }

    private fun playWakeChime() {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 90)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 200)
            scope.launch {
                delay(350)
                try { toneGen.release() } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    private fun triggerBackgroundVoiceFlow() {
        if (isCooldown) return
        isCooldown = true
        _isListeningForCommand.value = true

        val isTrLog = preferences.appLanguage == "tr"
        AgentLogger.log(
            LogCategory.SESSION,
            if (isTrLog) "Arka plan uyandırma algılandı" else "Background wake-word detected",
            preferences.wakeWordPhrase
        )

        scope.launch {
            releaseMicOnly()
            playWakeChime()

            val app = application as? OdkanApplication
            val voiceManager = app?.orchestrator?.voiceManager
            val lang = preferences.appLanguage
            val isTr = lang == "tr"
            val defaultGreeting = if (isTr) "Buyurun, dinliyorum" else "Yes, I am listening"
            val greeting = preferences.wakeWordGreeting.ifBlank { defaultGreeting }
            voiceManager?.speakAndWait(greeting)

            // MainActivity'yi ön plana çıkarmadan arka planda komutu dinle (duymazsa 1 kez daha dene)
            var spokenCommand = listenOnceHeadless(timeoutMs = 12000L)
            if (spokenCommand.isNullOrBlank()) {
                voiceManager?.speakAndWait(
                    if (isTr) "Sizi duyamadım, lütfen tekrar söyleyin." else "I couldn't hear you, please say that again."
                )
                spokenCommand = listenOnceHeadless(timeoutMs = 12000L)
            }
            if (spokenCommand.isNullOrBlank()) {
                voiceManager?.speak(if (isTr) "Ses algılanamadı." else "No speech detected.")
                _isListeningForCommand.value = false
                restartMicListener()
                return@launch
            }

            AgentLogger.log(LogCategory.SESSION, "Background voice command received", spokenCommand)
            val isConfirmed = if (!preferences.confirmBeforeRunning) {
                true
            } else {
                val confirmPrompt = if (isTr) "$spokenCommand. İşlemlere başlayayım mı?" else "$spokenCommand. Should I start?"
                voiceManager?.speakAndWait(confirmPrompt)

                val confirmReply = listenOnceHeadless(
                    timeoutMs = 9000L,
                    minLengthMs = 1200L,
                    silenceMs = 1100L
                )?.lowercase(Locale(lang)).orEmpty()
                val confirmWords = normalizeWords(confirmReply)
                val rejectSet = setOf("hayir", "iptal", "dur", "vazgec", "yapma", "yok", "gonderme", "no", "cancel", "stop", "abort", "dont", "not")
                val acceptSet = setOf("evet", "basla", "tamam", "onay", "olur", "ok", "yap", "gonder", "yes", "start", "confirm", "go", "sure")
                confirmWords.none { it in rejectSet } && confirmWords.any { it in acceptSet }
            }

            _isUserSpeaking.value = false
            _isListeningForCommand.value = false

            if (isConfirmed) {
                scope.launch {
                    app?.orchestrator?.executeAutonomousGoal(
                        userGoal = spokenCommand,
                        mode = preferences.executionMode,
                        bringToFrontOnFinish = false
                    )
                }
                delay(400)
                restartMicListener()
                return@launch
            } else {
                voiceManager?.speak(if (isTr) "İşlem iptal edildi." else "Action cancelled.")
            }

            restartMicListener()
        }
    }

    private suspend fun listenOnceHeadless(
        timeoutMs: Long,
        minLengthMs: Long = 5000L,
        silenceMs: Long = 2200L
    ): String? {
        delay(250) // TTS yankısının tamamen bitmesi ve mikrofon odağının temizlenmesi için
        val deferred = CompletableDeferred<String?>()
        var recognizer: SpeechRecognizer? = null
        var lastSpeechMs = 0L

        mainHandler.post {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(this@WakeWordService)) {
                    deferred.complete(null)
                    return@post
                }
                val sr = SpeechRecognizer.createSpeechRecognizer(this@WakeWordService)
                recognizer = sr
                sr.setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isUserSpeaking.value = false
                    }
                    override fun onBeginningOfSpeech() {
                        lastSpeechMs = System.currentTimeMillis()
                        _isUserSpeaking.value = true
                    }
                    override fun onRmsChanged(rmsdB: Float) {
                        val now = System.currentTimeMillis()
                        if (rmsdB > 2.2f) {
                            lastSpeechMs = now
                            _isUserSpeaking.value = true
                        } else if (_isUserSpeaking.value && now - lastSpeechMs > 380L) {
                            _isUserSpeaking.value = false
                        }
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        _isUserSpeaking.value = false
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}

                    override fun onError(error: Int) {
                        _isUserSpeaking.value = false
                        val isTr = preferences.appLanguage == "tr"
                        AgentLogger.log(
                            LogCategory.ERROR,
                            if (isTr) "Arka plan ses dinleme hatası" else "Background speech listen error",
                            if (isTr) "Kod: $error" else "Code: $error"
                        )
                        if (deferred.isActive) deferred.complete(null)
                    }

                    override fun onResults(results: Bundle?) {
                        _isUserSpeaking.value = false
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (deferred.isActive) deferred.complete(text)
                    }
                })

                val sttLang = if (preferences.appLanguage == "tr") "tr-TR" else "en-US"
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttLang)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, minLengthMs)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
                }
                sr.startListening(intent)
            } catch (e: Exception) {
                _isUserSpeaking.value = false
                val isTr = preferences.appLanguage == "tr"
                AgentLogger.log(
                    LogCategory.ERROR,
                    if (isTr) "SpeechRecognizer başlatılamadı" else "SpeechRecognizer failed to start",
                    e.localizedMessage ?: ""
                )
                if (deferred.isActive) deferred.complete(null)
            }
        }

        val result = try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            _isUserSpeaking.value = false
        }
        mainHandler.post {
            try {
                recognizer?.stopListening()
                recognizer?.destroy()
            } catch (_: Exception) {}
        }
        return result
    }

    override fun onDestroy() {
        activeInstance = null
        _isUserSpeaking.value = false
        _isListeningForCommand.value = false
        scope.cancel()
        releaseMicOnly()
        try {
            model?.close()
        } catch (_: Exception) {}
        model = null
        super.onDestroy()
    }
}
