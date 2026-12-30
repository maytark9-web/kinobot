package ai.maytark.kinobot

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

/**
 * Live wake word test: shows the detection level and count so the sensitivity can be
 * tuned in a noisy place. It runs the same engine the background service uses.
 */
class WakeTestActivity : AppCompatActivity() {

    private lateinit var engine: WakeEngine
    private var running = false
    private var count = 0
    private lateinit var tvLevel: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvEvents: TextView
    private lateinit var btnToggle: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wake_test)
        tvLevel = findViewById(R.id.tvLevel)
        tvCount = findViewById(R.id.tvCount)
        tvEvents = findViewById(R.id.tvEvents)
        btnToggle = findViewById(R.id.btnToggle)
        val tvEngine = findViewById<TextView>(R.id.tvEngine)

        val settings = Settings.get(this)
        engine = if (settings.wakeEngine == "vosk") VoskEngine() else PorcupineEngine()
        if (!engine.isAvailable(this)) {
            val fallback: WakeEngine = if (engine is PorcupineEngine) VoskEngine() else PorcupineEngine()
            if (fallback.isAvailable(this)) {
                engine = fallback
                tvEngine.text = "المحرك: ${engine.label} (بديل) — ${engine.detail}"
            } else {
                tvEngine.text = "مفيش محرك جاهز. نزّل موديل Vosk أو حط AccessKey من الإعدادات."
            }
        } else {
            tvEngine.text = "المحرك: ${engine.label} — ${engine.detail}"
        }

        btnToggle.setOnClickListener {
            if (running) stopTest() else startTest()
        }
    }

    private fun startTest() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77)
            return
        }
        if (!engine.isAvailable(this)) {
            appendEvent("المحرك مش جاهز")
            return
        }
        count = 0
        tvCount.text = "عدد المرات: 0"
        running = true
        btnToggle.text = "وقف الاختبار"
        appendEvent("بدأ الاختبار")
        engine.start(this, Settings.get(this), onWake = { conf ->
            runOnUiThread {
                count++
                tvCount.text = "عدد المرات: $count"
                tvLevel.text = String.format("المستوى: %.0f%%", conf * 100)
                appendEvent("سمعت الاسم (ثقة ${(conf * 100).toInt()}%)")
            }
        }, onError = { msg ->
            runOnUiThread {
                appendEvent("خطأ: $msg")
                stopTest()
            }
        })
    }

    private fun stopTest() {
        running = false
        engine.stop()
        btnToggle.text = "ابدأ الاختبار"
        appendEvent("وقف الاختبار")
    }

    private fun appendEvent(line: String) {
        val current = tvEvents.text.toString()
        val next = if (current.isBlank()) line else "$current\n$line"
        tvEvents.text = next
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 77 && grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startTest()
        } else {
            appendEvent("محتاج إذن المايك")
        }
    }

    override fun onDestroy() {
        if (running) engine.stop()
        super.onDestroy()
    }
}
