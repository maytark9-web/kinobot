package ai.maytark.kinobot

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Thin wrapper over SpeechRecognizer.
 *
 * On API 31+ it uses the on-device recognizer (no audio leaves the phone). On older
 * versions it asks the system recognizer to prefer offline. If on-device recognition
 * for Arabic is not installed, [onError] reports that instead of silently uploading
 * the audio.
 */
class VoiceInput(
    private val context: Context,
    private val onReady: () -> Unit,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (Int, String) -> Unit,
    private val onEnd: () -> Unit,
    private val onRms: (Float) -> Unit = {}
) : RecognitionListener {

    private var recognizer: SpeechRecognizer? = null
    private var running = false

    var usedOnDevice: Boolean = false
        private set

    fun isListening(): Boolean = running

    fun start(lang: String, preferOnDevice: Boolean) {
        stopInternal()
        val wantOnDevice = preferOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        var rec = create(wantOnDevice)
        if (rec == null && wantOnDevice) {
            rec = create(false)
        }
        if (rec == null) {
            running = false
            onError(-1, "التعرف على الكلام مش متاح على الجهاز")
            return
        }
        usedOnDevice = wantOnDevice
        recognizer = rec
        running = true
        rec.setRecognitionListener(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (preferOnDevice) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
        try {
            rec.startListening(intent)
        } catch (t: Throwable) {
            running = false
            onError(-1, "مش قادر أبدأ السماع: ${t.message}")
        }
    }

    private fun create(onDevice: Boolean): SpeechRecognizer? {
        return try {
            if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        } catch (t: Throwable) {
            null
        }
    }

    fun stopListening() {
        try {
            recognizer?.stopListening()
        } catch (_: Throwable) {
        }
    }

    fun cancel() {
        stopInternal()
    }

    private fun stopInternal() {
        running = false
        val r = recognizer
        recognizer = null
        if (r != null) {
            try {
                r.cancel()
            } catch (_: Throwable) {
            }
            try {
                r.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {
        onReady()
    }

    override fun onBeginningOfSpeech() {}

    /** Real microphone loudness, mapped to 0..1 for the wave bars. */
    override fun onRmsChanged(rmsdB: Float) {
        if (!running) return
        val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        onRms(level)
    }

    override fun onBufferReceived(buffer: ByteArray?) {}

    override fun onEndOfSpeech() {
        onEnd()
    }

    override fun onError(error: Int) {
        running = false
        onError(error, describe(error))
    }

    override fun onResults(results: Bundle?) {
        running = false
        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        val text = list?.firstOrNull()?.trim().orEmpty()
        if (text.isEmpty()) {
            onError(7, "مسمعتش حاجة، جرب تاني")
        } else {
            onFinal(text)
        }
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        val text = list?.firstOrNull()?.trim().orEmpty()
        if (text.isNotEmpty()) onPartial(text)
    }

    override fun onEvent(eventType: Int, params: Bundle?) {}

    companion object {
        fun onDeviceSupported(context: Context): Boolean {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                } else {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                }
            } catch (t: Throwable) {
                false
            }
        }

        fun describe(error: Int): String {
            return when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "مشكلة في المايك"
                SpeechRecognizer.ERROR_CLIENT -> "الطلب اتلغى"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "محتاج إذن المايك"
                SpeechRecognizer.ERROR_NETWORK -> "التعرف محتاج نت"
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "التعرف محتاج نت"
                SpeechRecognizer.ERROR_NO_MATCH -> "مسمعتش حاجة واضحة"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "المستمع مشغول، جرب تاني"
                SpeechRecognizer.ERROR_SERVER -> "خدمة التعرف رجعت خطأ"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "مفيش كلام"
                12 -> "اللغة دي مش مدعومة في التعرف على الجهاز"
                13 -> "موديل اللغة مش متحمّل على الجهاز"
                14 -> "مش قادر أتحقق من دعم اللغة على الجهاز"
                else -> "خطأ في التعرف ($error)"
            }
        }
    }
}
