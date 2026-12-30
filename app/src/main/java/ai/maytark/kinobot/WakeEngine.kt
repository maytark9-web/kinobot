package ai.maytark.kinobot

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A wake word engine. Both implementations only listen; the expensive parts (speech
 * recognition, the parser, any network call) start after [onWake] fires.
 */
interface WakeEngine {
    val label: String
    val detail: String
    fun isAvailable(context: Context): Boolean
    fun start(context: Context, settings: Settings, onWake: (Float) -> Unit, onError: (String) -> Unit)
    fun stop()
}

/**
 * Engine 1: Porcupine. Lowest battery and the best in a noisy room, but it needs a free
 * Picovoice AccessKey. A custom «كينو» keyword is a .ppn file from the Picovoice console;
 * without it only the built-in keywords work.
 */
class PorcupineEngine : WakeEngine {

    override val label: String = "Porcupine"

    override val detail: String
        get() = "أحسن في الزحمة وأقل بطارية. محتاج AccessKey، و«كينو» محتاج ملف .ppn من Picovoice."

    private var manager: Any? = null

    override fun isAvailable(context: Context): Boolean {
        val s = Settings.get(context)
        return s.porcupineKey.isNotBlank()
    }

    override fun start(context: Context, settings: Settings, onWake: (Float) -> Unit, onError: (String) -> Unit) {
        val key = settings.porcupineKey
        if (key.isBlank()) {
            onError("مفيش AccessKey لـ Porcupine")
            return
        }
        try {
            val custom = File(File(context.filesDir, "keywords"), "kino.ppn")
            val builder = ai.picovoice.porcupine.PorcupineManager.Builder()
                .setAccessKey(key)
                .setSensitivity(settings.wakeSensitivity)
            if (custom.exists()) {
                builder.setKeywordPath(custom.absolutePath)
            } else {
                builder.setKeyword(ai.picovoice.porcupine.Porcupine.BuiltInKeyword.COMPUTER)
            }
            val m = builder.build(context) { _: Int ->
                onWake(1f)
            }
            m.start()
            manager = m
        } catch (t: Throwable) {
            onError("Porcupine مش راضي يشتغل: ${t.message}")
        }
    }

    override fun stop() {
        val m = manager as? ai.picovoice.porcupine.PorcupineManager
        manager = null
        try {
            m?.stop()
            m?.delete()
        } catch (_: Throwable) {
        }
    }
}

/**
 * Engine 2: Vosk with a grammar restricted to the wake words. No account, no key.
 * Heavier on the battery and weaker in noise, and it needs a one-time model download.
 */
class VoskEngine : WakeEngine {

    override val label: String = "Vosk"

    override val detail: String
        get() = "من غير حساب ولا مفتاح. أتقل على البطارية وأضعف في الزحمة، ومحتاج تنزّل موديل ٤٠ ميجا مرة واحدة."

    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var record: AudioRecord? = null

    override fun isAvailable(context: Context): Boolean {
        return modelDir(context).isDirectory && File(modelDir(context), "am").isDirectory
    }

    override fun start(context: Context, settings: Settings, onWake: (Float) -> Unit, onError: (String) -> Unit) {
        if (!isAvailable(context)) {
            onError("موديل Vosk مش متحمّل")
            return
        }
        if (running.get()) return
        running.set(true)
        val words = settings.wakeWords.split(",", "،")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("كينو", "kino") }
        val grammar = buildGrammar(words)
        thread = Thread {
            var rec: Recognizer? = null
            var model: Model? = null
            try {
                model = Model(modelDir(context).absolutePath)
                rec = Recognizer(model, 16000.0f, grammar)
                val minBuf = AudioRecord.getMinBufferSize(
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf, 4096)
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    onError("محتاج إذن المايك")
                    return@Thread
                }
                val ar = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize * 2
                )
                record = ar
                if (ar.state != AudioRecord.STATE_INITIALIZED) {
                    onError("مش قادر أفتح المايك")
                    return@Thread
                }
                ar.startRecording()
                val buf = ShortArray(bufSize)
                while (running.get()) {
                    val n = ar.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    val hit = if (rec.acceptWaveForm(buf, n)) {
                        match(rec.result, words)
                    } else {
                        match(rec.partialResult, words)
                    }
                    if (hit != null) {
                        onWake(hit)
                    }
                }
            } catch (t: Throwable) {
                onError("Vosk وقف: ${t.message}")
            } finally {
                running.set(false)
                try {
                    record?.stop()
                } catch (_: Throwable) {
                }
                try {
                    record?.release()
                } catch (_: Throwable) {
                }
                record = null
                try {
                    rec?.close()
                } catch (_: Throwable) {
                }
                try {
                    model?.close()
                } catch (_: Throwable) {
                }
            }
        }.also { it.start() }
    }

    override fun stop() {
        running.set(false)
        try {
            record?.stop()
        } catch (_: Throwable) {
        }
        thread?.join(600)
        thread = null
    }

    private fun match(json: String, words: List<String>): Float? {
        return try {
            val o = JSONObject(json)
            val text = o.optString("text").ifBlank { o.optString("partial") }
            val norm = LocalIntents.normalize(text)
            val hit = words.any { w ->
                val nw = LocalIntents.normalize(w)
                nw.isNotBlank() && norm.contains(nw)
            } || WakeWords.isWakeWord(norm)
            if (!hit) return null
            var best = 0.6f
            val arr = o.optJSONArray("result")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i)?.optDouble("conf", 0.0) ?: 0.0
                    if (c > best) best = c.toFloat()
                }
            }
            best
        } catch (t: Throwable) {
            null
        }
    }

    private fun buildGrammar(words: List<String>): String {
        val arr = JSONArray()
        for (w in WakeWords.grammar(words)) arr.put(w)
        return arr.toString()
    }

    companion object {
        fun modelDir(context: Context): File = File(context.filesDir, "vosk-model")
        const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        const val MODEL_LABEL = "vosk-model-small-en-us-0.15 (≈٤٠ ميجا)"
    }
}
