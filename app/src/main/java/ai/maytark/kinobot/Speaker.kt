package ai.maytark.kinobot

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Text to speech. Speaks Arabic when the device has an Arabic voice; otherwise it
 * reports that honestly and the UI keeps the text transcript.
 */
class Speaker(context: Context) {

    private val ctx: Context = context.applicationContext

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var player: android.media.MediaPlayer? = null
    private var queued: String? = null
    private val focus = AudioFocus(context.applicationContext)
    private val completions = HashMap<String, () -> Unit>()
    private var queuedDone: (() -> Unit)? = null

    var ready: Boolean = false
        private set

    var languageAvailable: Boolean = false
        private set

    var lastError: String? = null
        private set

    var onSpeaking: ((Boolean) -> Unit)? = null

    private var langTag: String = "ar-EG"

    /** Picked voice name ("" = the engine default for the language), plus rate and pitch. */
    private var voiceName: String = ""
    private var rate: Float = 1.0f
    private var pitch: Float = 1.0f

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    applyLanguage()
                    applyVoice()
                    val q = queued
                    val done = queuedDone
                    queued = null
                    queuedDone = null
                    if (q != null) speak(q, done)
                } else {
                    lastError = ctx.getString(R.string.spk_engine_missing)
                }
            }
            focus.onLost = {
                try {
                    tts?.stop()
                } catch (_: Throwable) {
                }
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    speaking = true
                    onSpeaking?.invoke(true)
                }

                override fun onDone(utteranceId: String?) {
                    finished(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    finished(utteranceId)
                }
            })
        } catch (t: Throwable) {
            lastError = ctx.getString(R.string.spk_engine_crashed, t.message.toString())
        }
    }

    /**
     * The user's voice choice: a named device voice, speed and pitch. Safe to call before
     * the engine is ready; the values are applied once it is.
     */
    fun configure(voiceName: String, rate: Float, pitch: Float) {
        this.voiceName = voiceName
        this.rate = rate.coerceIn(0.5f, 2.0f)
        this.pitch = pitch.coerceIn(0.5f, 2.0f)
        applyVoice()
    }

    fun configure(settings: Settings) {
        configure(settings.ttsVoice, settings.ttsRate, settings.ttsPitch)
    }

    /** The voice actually in use, for the settings screen to show honestly. */
    fun currentVoiceLabel(): String {
        val v = tts?.voice ?: return ctx.getString(R.string.spk_default_voice)
        val n = v.name ?: ""
        return if (n.isBlank()) ctx.getString(R.string.spk_default_voice) else n
    }

    private fun applyVoice() {
        val t = tts ?: return
        if (!ready) return
        try {
            if (voiceName.isNotBlank()) {
                val wanted = t.voices?.firstOrNull { it.name == voiceName }
                if (wanted != null) t.voice = wanted
            }
        } catch (_: Throwable) {
        }
        try {
            t.setSpeechRate(rate)
            t.setPitch(pitch)
        } catch (_: Throwable) {
        }
    }

    fun setLanguage(tag: String) {
        langTag = tag.ifBlank { "ar-EG" }
        applyLanguage()
    }

    private fun applyLanguage() {
        val t = tts ?: return
        val locale = try {
            Locale.forLanguageTag(langTag)
        } catch (t2: Throwable) {
            Locale("ar", "EG")
        }
        val res = t.setLanguage(locale)
        languageAvailable = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
        if (!languageAvailable) {
            val ar = t.setLanguage(Locale("ar", "EG"))
            languageAvailable = ar != TextToSpeech.LANG_MISSING_DATA && ar != TextToSpeech.LANG_NOT_SUPPORTED
        }
        applyVoice()
    }

    /** A fixed line by phrase id: the pack clip when there is one, device TTS otherwise. */
    fun say(id: String, onComplete: (() -> Unit)? = null) = speak(Phrases.text(id), onComplete)

    /**
     * Every app line goes through here: an exact match in the voice pack plays its clip,
     * anything else (and any clip that fails to load) falls back to device TTS. Never silence.
     */
    private fun speakTts(text: String, onComplete: (() -> Unit)? = null) {
        if (text.isBlank()) {
            onComplete?.invoke()
            return
        }
        val clipId = Phrases.clipIdFor(appContext, text)
        if (clipId != null && playClip(clipId, text, onComplete)) return
        speakTts(text, onComplete)
    }

    /** @return true when the clip started; false means the caller should use TTS. */
    private fun playClip(id: String, text: String, onComplete: (() -> Unit)?): Boolean {
        val path = findClip(id) ?: return false
        return try {
            stopClip()
            val mp = android.media.MediaPlayer()
            appContext.assets.openFd(path).use { fd ->
                mp.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            mp.setOnCompletionListener {
                speaking = false
                onSpeaking?.invoke(false)
                stopClip()
                try {
                    onComplete?.invoke()
                } catch (_: Throwable) {
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                speaking = false
                onSpeaking?.invoke(false)
                stopClip()
                speakTts(text, onComplete)
                true
            }
            mp.prepare()
            speaking = true
            onSpeaking?.invoke(true)
            mp.start()
            player = mp
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun stopClip() {
        try {
            player?.stop()
            player?.release()
        } catch (_: Throwable) {
        }
        player = null
    }

    /** The asset path for a clip id, or null when the pack has no file for it. */
    private fun findClip(id: String): String? {
        for (ext in Phrases.EXTENSIONS) {
            val path = "phrases/$id.$ext"
            try {
                appContext.assets.openFd(path).use { }
                return path
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun speak(text: String, onComplete: (() -> Unit)? = null) {
        if (text.isBlank()) {
            onComplete?.invoke()
            return
        }
        val t = tts
        if (!ready || t == null) {
            queued = text
            queuedDone = onComplete
            return
        }
        val id = "kino-${System.nanoTime()}"
        if (onComplete != null) completions[id] = onComplete
        focus.acquire()
        try {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        } catch (e: Throwable) {
            lastError = ctx.getString(R.string.spk_speak_failed, e.message.toString())
            finished(id)
        }
    }

    /** TTS finished or failed: release the focus, then hand control back. */
    private fun finished(utteranceId: String?) {
        speaking = false
        onSpeaking?.invoke(false)
        focus.release()
        val cb = if (utteranceId != null) completions.remove(utteranceId) else null
        try {
            cb?.invoke()
        } catch (_: Throwable) {
        }
    }

    /** True while the assistant is speaking, so the mic can stay closed. */
    fun isSpeaking(): Boolean = speaking

    private var speaking: Boolean = false

    fun stop() {
        stopClip()
        try {
            tts?.stop()
        } catch (_: Throwable) {
        }
        focus.release()
        completions.clear()
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        focus.release()
        completions.clear()
        tts = null
        ready = false
    }
}
