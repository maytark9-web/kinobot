package ai.maytark.kinobot

import android.content.Context
import java.util.Locale

/**
 * The honest state of the app's voice, in one line, for the settings screen.
 *
 * It reports what is actually on the phone: how many clips the phrase pack carries, whether a
 * neural voice model is installed, whether it loaded, and the last measured first-synthesis
 * time. Nothing here guesses: an unmeasured number stays unmeasured.
 */
object VoiceStatus {

    private const val MODEL_DIR = "voice-model"

    fun packClipCount(context: Context): Int {
        return try {
            context.applicationContext.assets.list("phrases")
                ?.count { it.endsWith(".wav") || it.endsWith(".ogg") || it.endsWith(".mp3") || it.endsWith(".m4a") }
                ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    /** True when a neural model has been copied into app storage (no model ships in 1.3). */
    fun modelPresent(context: Context): Boolean {
        val dir = java.io.File(context.filesDir, MODEL_DIR)
        return dir.isDirectory && (dir.listFiles()?.any { it.name.endsWith(".onnx") } == true)
    }

    fun modelLoaded(context: Context, loaded: Boolean): String = if (loaded) context.getString(R.string.vs_loaded) else context.getString(R.string.vs_not_loaded)

    fun lastLatency(context: Context): Long {
        val prefs = context.getSharedPreferences("kino_voice", Context.MODE_PRIVATE)
        return prefs.getLong("first_synth_ms", -1L)
    }

    fun recordLatency(context: Context, ms: Long) {
        context.getSharedPreferences("kino_voice", Context.MODE_PRIVATE)
            .edit().putLong("first_synth_ms", ms).apply()
    }

    /** One Arabic paragraph, the way the settings screen shows it. */
    fun line(context: Context, settings: Settings, loaded: Boolean = false): String {
        val clips = packClipCount(context)
        val model = if (modelPresent(context)) context.getString(R.string.vs_present) else context.getString(R.string.vs_missing)
        val latency = lastLatency(context)
        val measured = if (latency > 0) String.format(Locale.US, context.getString(R.string.vs_ms), latency.toFloat())
        else context.getString(R.string.vs_not_measured)
        return buildString {
            append(context.getString(R.string.vs_clips, clips))
            append(context.getString(R.string.vs_neural, model, modelLoaded(context, loaded)))
            append(context.getString(R.string.vs_first_speech, measured))
            append(context.getString(R.string.vs_fallback_note))
        }
    }
}
