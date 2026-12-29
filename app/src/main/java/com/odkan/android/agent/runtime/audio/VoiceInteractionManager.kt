package com.odkan.android.agent.runtime.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.odkan.android.agent.engine.AgentLogger
import com.odkan.android.agent.engine.LogCategory
import com.odkan.android.agent.settings.AgentPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class TtsVoiceOption(
    val name: String,
    val label: String,
    val isLocal: Boolean
)

/**
 * Türkçe Sesli Geri Bildirim (TTS) yöneticisi.
 * Ses seçimi (local/network), ton (pitch) ve hız (speechRate) ayarlarını destekler.
 */
class VoiceInteractionManager(private val context: Context) {

    private val preferences = AgentPreferences(context)
    private var tts: TextToSpeech? = null
    @Volatile
    private var isReady: Boolean = false
    @Volatile
    private var lastEngineInfo: String = "Initializing…"
    private val activeUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val speakingIds = ConcurrentHashMap.newKeySet<String>()
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    init {
        initEngine(enginePackage = "com.google.android.tts", allowFallbackToDefault = true)
    }

    private fun initEngine(enginePackage: String?, allowFallbackToDefault: Boolean) {
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )

                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        utteranceId?.let { speakingIds.add(it) }
                        _isSpeaking.value = true
                    }
                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let {
                            speakingIds.remove(it)
                            activeUtterances.remove(it)?.complete(Unit)
                        }
                        _isSpeaking.value = speakingIds.isNotEmpty()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let {
                            speakingIds.remove(it)
                            activeUtterances.remove(it)?.complete(Unit)
                        }
                        _isSpeaking.value = speakingIds.isNotEmpty()
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        utteranceId?.let {
                            speakingIds.remove(it)
                            activeUtterances.remove(it)?.complete(Unit)
                        }
                        _isSpeaking.value = speakingIds.isNotEmpty()
                    }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        utteranceId?.let {
                            speakingIds.remove(it)
                            activeUtterances.remove(it)?.complete(Unit)
                        }
                        _isSpeaking.value = speakingIds.isNotEmpty()
                    }
                })

                val loc = targetLocale()
                val res = tts?.setLanguage(loc)
                val currentEngine = enginePackage ?: tts?.defaultEngine ?: "unknown"

                if ((res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) &&
                    allowFallbackToDefault
                ) {
                    tts?.shutdown()
                    initEngine(enginePackage = null, allowFallbackToDefault = false)
                    return@OnInitListener
                }

                val langInfo = if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                    "${loc.toLanguageTag()} missing (code=$res), fallback=${Locale.getDefault()}"
                } else {
                    "${loc.toLanguageTag()} active"
                }

                isReady = true
                applyVoiceSettings(
                    voiceName = preferences.ttsVoiceName,
                    pitch = preferences.ttsPitch,
                    speechRate = preferences.ttsSpeechRate
                )
                lastEngineInfo = "$currentEngine ($langInfo)"

                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val vol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
                val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
                val lCtx = AgentPreferences.localizedContext(context, preferences.appLanguage)
                AgentLogger.log(
                    category = LogCategory.SESSION,
                    title = lCtx.getString(com.odkan.android.agent.R.string.tts_ready),
                    detail = "Engine: $currentEngine | $langInfo | Media Vol: $vol/$maxVol"
                )
            } else {
                if (allowFallbackToDefault) {
                    initEngine(enginePackage = null, allowFallbackToDefault = false)
                } else {
                    val lCtx = AgentPreferences.localizedContext(context, preferences.appLanguage)
                    lastEngineInfo = lCtx.getString(com.odkan.android.agent.R.string.tts_error, status)
                    AgentLogger.log(
                        category = LogCategory.ERROR,
                        title = lCtx.getString(com.odkan.android.agent.R.string.tts_failed),
                        detail = "Status: $status"
                    )
                }
            }
        }

        tts = if (enginePackage != null) {
            TextToSpeech(context.applicationContext, listener, enginePackage)
        } else {
            TextToSpeech(context.applicationContext, listener)
        }
    }

    private fun targetLocale(lang: String = preferences.appLanguage): Locale {
        return if (lang == "tr") Locale("tr", "TR") else Locale.US
    }

    fun updateLanguage(lang: String) {
        if (!isReady) return
        val loc = targetLocale(lang)
        tts?.setLanguage(loc)
        // Eski dilin sesi kayıtlıysa yeni dili ezmemesi için yalnızca yeni dille eşleşen sesi uygula
        val savedVoice = preferences.ttsVoiceName
        val matchesLang = if (savedVoice.isNotBlank()) {
            try {
                tts?.voices?.firstOrNull { it.name == savedVoice }
                    ?.locale?.language.equals(lang, ignoreCase = true)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        val voiceToApply = if (matchesLang) savedVoice else ""
        if (!matchesLang && savedVoice.isNotBlank()) {
            preferences.ttsVoiceName = ""
        }
        applyVoiceSettings(
            voiceName = voiceToApply,
            pitch = preferences.ttsPitch,
            speechRate = preferences.ttsSpeechRate
        )
    }

    fun getTurkishVoices(): List<TtsVoiceOption> = getAvailableVoices()

    fun getAvailableVoices(): List<TtsVoiceOption> {
        if (!isReady) return emptyList()
        val lang = preferences.appLanguage
        val langLabel = if (lang == "tr") "Türkçe" else "English"
        val voices = try {
            tts?.voices ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
        return voices
            .filter { it.locale?.language.equals(lang, ignoreCase = true) }
            .map { v ->
                val isLocal = !v.isNetworkConnectionRequired
                TtsVoiceOption(
                    name = v.name,
                    label = "$langLabel (${v.name})",
                    isLocal = isLocal
                )
            }
            .sortedWith(compareByDescending<TtsVoiceOption> { it.isLocal }.thenBy { it.name })
    }

    fun applyVoiceSettings(voiceName: String, pitch: Float, speechRate: Float) {
        if (!isReady) return
        tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
        tts?.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
        if (voiceName.isNotBlank()) {
            try {
                val match = tts?.voices?.firstOrNull { it.name == voiceName }
                if (match != null) {
                    tts?.voice = match
                }
            } catch (_: Exception) {}
        }
    }

    private fun sanitizeForSpeech(raw: String): String {
        val noMarkdown = raw
            .replace("**", "")
            .replace("*", "")
            .replace("###", "")
            .replace("##", "")
            .replace("#", "")
            .replace("`", "")
            .replace("_", " ")
        val sb = StringBuilder(noMarkdown.length)
        var i = 0
        while (i < noMarkdown.length) {
            val cp = noMarkdown.codePointAt(i)
            val charCount = Character.charCount(cp)
            val type = Character.getType(cp)
            val isEmojiOrSymbol = type == Character.OTHER_SYMBOL.toInt() ||
                type == Character.SURROGATE.toInt() ||
                cp == 0xFE0F || cp == 0x200D
            if (!isEmojiOrSymbol) {
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun speak(text: String, flush: Boolean = false) {
        val clean = sanitizeForSpeech(text)
        if (!isReady || clean.isBlank()) return
        val id = UUID.randomUUID().toString()
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
        }
        val res = tts?.speak(clean, mode, params, id)
        if (res != TextToSpeech.SUCCESS) {
            val isTr = preferences.appLanguage == "tr"
            AgentLogger.log(
                LogCategory.ERROR,
                if (isTr) "TTS konuşma hatası" else "TTS speak error",
                if (isTr) "Sonuç: $res | Metin: $clean" else "Result: $res | Text: $clean"
            )
        }
    }

    suspend fun speakAndWait(text: String) {
        val clean = sanitizeForSpeech(text)
        if (!isReady || clean.isBlank()) {
            val isTr = preferences.appLanguage == "tr"
            AgentLogger.log(
                LogCategory.ERROR,
                if (isTr) "TTS hazır değil (speakAndWait atlandı)" else "TTS not ready (speakAndWait skipped)",
                "isReady=$isReady"
            )
            return
        }
        val id = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Unit>()
        activeUtterances[id] = deferred
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
        }
        try {
            val res = tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, id)
            if (res != TextToSpeech.SUCCESS) {
                AgentLogger.log(LogCategory.ERROR, "TTS speakAndWait failed", "Result: $res")
                return
            }
            val estimatedTimeoutMs = (clean.length * 100L).coerceIn(2500L, 35000L)
            withTimeoutOrNull(estimatedTimeoutMs) {
                deferred.await()
            }
            var extraWait = 0
            while (tts?.isSpeaking == true && extraWait < 40) {
                kotlinx.coroutines.delay(150)
                extraWait++
            }
        } finally {
            activeUtterances.remove(id)
        }
    }

    fun runDiagnosticTest(): String {
        if (!isReady) {
            return if (preferences.appLanguage == "tr") {
                "Sesli motor henüz hazır değil: $lastEngineInfo"
            } else {
                "Voice engine is not ready yet: $lastEngineInfo"
            }
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val vol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1

        try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 90)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
            tone.release()
        } catch (_: Exception) {}

        val sampleText = if (preferences.appLanguage == "tr") {
            "Odkan ses testi. Sesim geliyor mu?"
        } else {
            "Odkan voice test. Can you hear me?"
        }
        speak(sampleText, flush = true)

        return if (vol == 0) {
            if (preferences.appLanguage == "tr") {
                "Telefon medya sesi KAPALI (0/$maxVol)! Lütfen ses açma tuşuna basın. Motor: $lastEngineInfo"
            } else {
                "Device media volume is MUTED (0/$maxVol)! Please turn up the volume. Engine: $lastEngineInfo"
            }
        } else {
            "OK ($vol/$maxVol) | $lastEngineInfo"
        }
    }

    fun stop() {
        tts?.stop()
        speakingIds.clear()
        _isSpeaking.value = false
        activeUtterances.values.forEach { it.complete(Unit) }
        activeUtterances.clear()
    }

    fun shutdown() {
        isReady = false
        stop()
        tts?.shutdown()
        tts = null
    }
}
