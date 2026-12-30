package ai.maytark.kinobot

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * The voice chooser: every voice the device's own TTS engine offers, each one previewable,
 * plus a saved default, speed and pitch.
 *
 * A cloned voice of the user's own is a separate thing: it needs a cloud service and the
 * user's own key, so this screen keeps a named slot for it and says so instead of pretending.
 */
class VoiceActivity : AppCompatActivity() {

    private lateinit var settings: Settings
    private var tts: TextToSpeech? = null
    private var ready = false

    private lateinit var list: LinearLayout
    private lateinit var tvSelected: TextView
    private lateinit var tvRate: TextView
    private lateinit var tvPitch: TextView
    private lateinit var tvEngine: TextView
    private lateinit var preview: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice)
        settings = Settings.get(this)

        list = findViewById(R.id.voiceList)
        tvSelected = findViewById(R.id.tvSelectedVoice)
        tvRate = findViewById(R.id.tvRateValue)
        tvPitch = findViewById(R.id.tvPitchValue)
        tvEngine = findViewById(R.id.tvEngineState)
        preview = findViewById(R.id.edPreview)

        findViewById<MaterialButton>(R.id.btnVoiceBack).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btnPreview).setOnClickListener { speakPreview(settings.ttsVoice) }
        findViewById<MaterialButton>(R.id.btnDefaultVoice).setOnClickListener {
            settings.ttsVoice = ""
            render()
        }

        val seekRate = findViewById<SeekBar>(R.id.seekRate)
        seekRate.progress = rateToProgress(settings.ttsRate)
        seekRate.setOnSeekBarChangeListener(slider { p ->
            settings.ttsRate = progressToValue(p)
            renderLabels()
        })

        val seekPitch = findViewById<SeekBar>(R.id.seekPitch)
        seekPitch.progress = rateToProgress(settings.ttsPitch)
        seekPitch.setOnSeekBarChangeListener(slider { p ->
            settings.ttsPitch = progressToValue(p)
            renderLabels()
        })

        renderLabels()
        renderSelected()
        findViewById<TextView>(R.id.tvVoiceStatus).text = VoiceStatus.line(this, settings)
        tvEngine.text = getString(R.string.vc_preparing)

        tts = TextToSpeech(this) { status ->
            ready = status == TextToSpeech.SUCCESS
            val t = tts
            if (!ready || t == null) {
                tvEngine.text = getString(R.string.vc_engine_missing)
                return@TextToSpeech
            }
            try {
                t.setLanguage(locale())
            } catch (_: Throwable) {
            }
            val engineName = try {
                t.defaultVoice?.name ?: getString(R.string.vc_default)
            } catch (_: Throwable) {
                getString(R.string.vc_default)
            }
            tvEngine.text = getString(R.string.vc_engine_ready, engineName)
            render()
        }
    }

    override fun onDestroy() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
        super.onDestroy()
    }

    // ------------------------------------------------------------- voice list

    private fun locale(): Locale {
        val tag = settings.speechLang.ifBlank { "ar-EG" }
        return try {
            Locale.forLanguageTag(tag)
        } catch (_: Throwable) {
            Locale("ar", "EG")
        }
    }

    private fun render() {
        list.removeAllViews()
        val t = tts ?: return
        val voices: List<Voice> = try {
            t.voices?.toList().orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
        if (voices.isEmpty()) {
            list.addView(note(getString(R.string.vc_no_voices)))
            renderSelected()
            return
        }
        val lang = locale().language
        val sorted = voices
            .filter { it.locale != null }
            .sortedWith(
                compareByDescending<Voice> { it.locale.language == lang }
                    .thenBy { it.locale.toLanguageTag() }
                    .thenBy { it.name }
            )
        var shownHeader = false
        for (v in sorted) {
            val sameLang = v.locale.language == lang
            if (!shownHeader && !sameLang) {
                shownHeader = true
                list.addView(sectionLabel(getString(R.string.vc_other_langs)))
            }
            list.addView(row(v))
        }
        renderSelected()
    }

    private fun row(v: Voice): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(6), 0, dp(6))

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        texts.layoutParams = lp

        val selected = settings.ttsVoice == v.name
        val name = TextView(this)
        name.text = if (selected) "✓ ${v.name}" else v.name
        name.setTextColor(
            ContextCompat.getColor(this, if (selected) R.color.accent else R.color.text_primary)
        )
        name.textSize = 16f
        name.setTypeface(name.typeface, android.graphics.Typeface.NORMAL)
        texts.addView(name)

        val sub = TextView(this)
        sub.text = getString(R.string.vc_quality, v.locale.toLanguageTag(), v.quality)
        sub.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        sub.textSize = 12f
        texts.addView(sub)

        row.addView(texts)

        val tryBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        tryBtn.text = getString(R.string.vc_hear)
        tryBtn.textSize = 13f
        tryBtn.isAllCaps = false
        tryBtn.minWidth = 0
        tryBtn.setPadding(dp(10), 0, dp(10), 0)
        tryBtn.setOnClickListener { speakPreview(v.name) }
        row.addView(tryBtn)

        row.setOnClickListener {
            settings.ttsVoice = v.name
            render()
        }
        return row
    }

    private fun note(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        tv.textSize = 14f
        tv.setPadding(0, dp(8), 0, dp(8))
        return tv
    }

    private fun sectionLabel(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.setTextColor(ContextCompat.getColor(this, R.color.accent))
        tv.textSize = 13f
        tv.setPadding(0, dp(12), 0, dp(4))
        return tv
    }

    private fun renderSelected() {
        tvSelected.text = getString(R.string.vc_selected) + settings.ttsVoice.ifBlank { getString(R.string.vc_default_voice) }
    }

    // ------------------------------------------------------------- preview

    private fun speakPreview(voiceName: String) {
        val t = tts ?: return
        if (!ready) {
            tvEngine.text = getString(R.string.vc_engine_preparing)
            return
        }
        val line = preview.text.toString().trim().ifBlank { getString(R.string.vc_sample) }
        try {
            if (voiceName.isBlank()) {
                t.setLanguage(locale())
            } else {
                val v = t.voices?.firstOrNull { it.name == voiceName }
                if (v != null) t.voice = v
            }
            t.setSpeechRate(settings.ttsRate)
            t.setPitch(settings.ttsPitch)
            t.speak(line, TextToSpeech.QUEUE_FLUSH, null, "kino-voice-preview")
        } catch (e: Throwable) {
            tvEngine.text = getString(R.string.vc_speak_failed, e.message.toString())
        }
    }

    // ------------------------------------------------------------- sliders

    private fun rateToProgress(value: Float): Int = (((value.coerceIn(0.5f, 2.0f) - 0.5f) * 100f)).toInt()

    private fun progressToValue(progress: Int): Float = 0.5f + progress / 100f

    private fun renderLabels() {
        tvRate.text = String.format(Locale.US, "السرعة: %.2f×", settings.ttsRate)
        tvPitch.text = String.format(Locale.US, "النبرة: %.2f×", settings.ttsPitch)
    }

    private fun slider(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) onChange(progress)
        }

        override fun onStartTrackingTouch(bar: SeekBar?) {}

        override fun onStopTrackingTouch(bar: SeekBar?) {}
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
