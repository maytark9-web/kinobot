package ai.maytark.kinobot

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * The in-call panel: a transcript of what the speaker is saying, and a line Kino says out loud
 * so the other side of the call hears it.
 *
 * It listens through the microphone and speaks through the speaker. It does not tap the call
 * audio: Android does not hand an app the call stream without root, and the panel says so on
 * screen rather than implying it can.
 */
class InCallPanelActivity : AppCompatActivity() {

    private lateinit var settings: Settings
    private lateinit var tvTranscript: TextView
    private lateinit var tvState: TextView
    private lateinit var edLine: EditText
    private var voice: VoiceInput? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var listening = false
    private val lines = ArrayList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_incall)
        settings = Settings.get(this)

        tvTranscript = findViewById(R.id.tvTranscript)
        tvState = findViewById(R.id.tvInCallState)
        edLine = findViewById(R.id.edLine)

        findViewById<MaterialButton>(R.id.btnClosePanel).setOnClickListener { finish() }
        findViewById<MaterialButton>(R.id.btnListen).setOnClickListener { toggleListening() }
        findViewById<MaterialButton>(R.id.btnSay).setOnClickListener { sayLine() }
        findViewById<MaterialButton>(R.id.btnClearTranscript).setOnClickListener {
            lines.clear()
            render()
        }

        voice = VoiceInput(
            this,
            onReady = { runOnUiThread { tvState.text = "بيسمع…" } },
            onPartial = { partial -> runOnUiThread { tvState.text = "بيسمع: $partial" } },
            onFinal = { text ->
                runOnUiThread {
                    if (text.isNotBlank()) {
                        lines.add(text.trim())
                        render()
                    }
                    if (listening) restartSoon()
                }
            },
            onError = { code, message ->
                runOnUiThread {
                    tvState.text = when (code) {
                        7 -> "مفيش كلام مسموع. جرّب تاني."
                        6, 1 -> "النظام مانع المايك وقت المكالمة على الجهاز ده."
                        else -> message
                    }
                    if (listening) restartSoon()
                }
            },
            onEnd = {}
        )

        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                try {
                    tts?.setLanguage(
                        try {
                            Locale.forLanguageTag(settings.speechLang.ifBlank { "ar-EG" })
                        } catch (_: Throwable) {
                            Locale("ar", "EG")
                        }
                    )
                    tts?.setSpeechRate(settings.ttsRate)
                    tts?.setPitch(settings.ttsPitch)
                    settings.ttsVoice.takeIf { it.isNotBlank() }?.let { name ->
                        tts?.voices?.firstOrNull { it.name == name }?.let { tts?.voice = it }
                    }
                } catch (_: Throwable) {
                }
            }
        }

        render()
    }

    override fun onDestroy() {
        listening = false
        voice?.cancel()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
        super.onDestroy()
    }

    // ------------------------------------------------------------- transcript

    private fun toggleListening() {
        if (listening) {
            listening = false
            voice?.stopListening()
            tvState.text = "السماع مقفول"
            findViewById<MaterialButton>(R.id.btnListen).text = "ابدأ السماع"
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        listening = true
        findViewById<MaterialButton>(R.id.btnListen).text = "اقفل السماع"
        voice?.start(settings.speechLang, false)
        tvState.text = "بيسمع…"
    }

    private fun restartSoon() {
        tvTranscript.postDelayed({
            if (listening) {
                try {
                    voice?.start(settings.speechLang, false)
                } catch (_: Throwable) {
                }
            }
        }, 600)
    }

    private fun render() {
        if (lines.isEmpty()) {
            tvTranscript.text = "لسه مفيش كلام متسجل. دوس «ابدأ السماع» وخلي المكالمة على السماعة."
        } else {
            tvTranscript.text = lines.joinToString("\n")
        }
    }

    // ------------------------------------------------------------- speak

    private fun sayLine() {
        val text = edLine.text.toString().trim()
        if (text.isBlank()) {
            tvState.text = "اكتب الجملة الأول."
            return
        }
        val t = tts
        if (t == null || !ttsReady) {
            tvState.text = "محرك الصوت لسه مش جاهز."
            return
        }
        val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val wasSpeaker = try {
            audio?.isSpeakerphoneOn ?: false
        } catch (_: Throwable) {
            false
        }
        try {
            audio?.mode = AudioManager.MODE_IN_COMMUNICATION
            audio?.isSpeakerphoneOn = true
        } catch (_: Throwable) {
        }
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, params, "kino-incall")
        tvState.text = "بينطق الجملة على السماعة…"
        tvTranscript.postDelayed({
            try {
                audio?.isSpeakerphoneOn = wasSpeaker
                audio?.mode = AudioManager.MODE_NORMAL
            } catch (_: Throwable) {
            }
        }, 9000)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) toggleListening() else tvState.text = "من غير إذن المايك مفيش سماع."
        }
    }

    companion object {
        private const val REQ_MIC = 2201
    }
}
