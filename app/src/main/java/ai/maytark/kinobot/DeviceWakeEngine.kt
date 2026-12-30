package ai.maytark.kinobot

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Engine 3: the recogniser that is already on the phone. No key, no download, nothing to
 * set up — which is why it is the fallback. It listens in short turns and restarts itself,
 * so it costs more battery than Porcupine. It only reports a wake when the words it hears
 * actually contain the name.
 */
class DeviceWakeEngine : WakeEngine {

    override val label: String = "محرك التليفون"

    override val detail: String
        get() = "من غير مفتاح ولا تحميل. أتقل على البطارية وأضعف في الزحمة من Porcupine."

    private val running = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())
    private var voice: VoiceInput? = null
    private var errors = 0
    private var warned = false

    override fun isAvailable(context: Context): Boolean =
        SpeechRecognizer.isRecognitionAvailable(context)

    override fun start(context: Context, settings: Settings, onWake: (Float) -> Unit, onError: (String) -> Unit) {
        if (!isAvailable(context)) {
            onError("التعرف على الكلام مش متاح على الجهاز ده. محتاج AccessKey لـ Porcupine أو موديل Vosk.")
            return
        }
        running.set(true)
        errors = 0
        warned = false
        listen(context, settings, onWake, onError)
    }

    private fun listen(context: Context, settings: Settings, onWake: (Float) -> Unit, onError: (String) -> Unit) {
        if (!running.get()) return
        val words = settings.wakeWords.split(",", "،").map { it.trim() }.filter { it.isNotBlank() }
        val v = VoiceInput(
            context.applicationContext,
            onReady = { errors = 0 },
            onPartial = { partial ->
                if (running.get() && heard(partial, words)) {
                    running.set(false)
                    stopVoice()
                    onWake(1f)
                }
            },
            onFinal = { text ->
                if (running.get() && heard(text, words)) {
                    running.set(false)
                    stopVoice()
                    onWake(1f)
                } else {
                    again(context, settings, onWake, onError, 350)
                }
            },
            onError = { _, message ->
                if (running.get()) {
                    errors++
                    if (errors >= 4 && !warned) {
                        warned = true
                        running.set(false)
                        stopVoice()
                        onError(if (message.isBlank()) "محرك التليفون مش راضي يسمع." else message)
                    } else {
                        again(context, settings, onWake, onError, 1200)
                    }
                }
            },
            onEnd = {
                again(context, settings, onWake, onError, 250)
            }
        )
        voice = v
        v.start(settings.speechLang, preferOnDevice = true)
    }

    private fun again(context: Context, settings: Settings, onWake: (Float) -> Unit, onError: (String) -> Unit, delayMs: Long) {
        if (!running.get()) return
        handler.postDelayed({ listen(context, settings, onWake, onError) }, delayMs)
    }

    private fun heard(text: String, words: List<String>): Boolean {
        if (text.isBlank()) return false
        val n = LocalIntents.normalize(text)
        if (WakeWords.isWakeWord(n)) return true
        return words.any { w ->
            val nw = LocalIntents.normalize(w)
            nw.isNotBlank() && n.contains(nw)
        }
    }

    private fun stopVoice() {
        try {
            voice?.cancel()
        } catch (_: Throwable) {
        }
        voice = null
    }

    override fun stop() {
        running.set(false)
        handler.removeCallbacksAndMessages(null)
        stopVoice()
    }
}
