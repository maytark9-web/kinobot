package ai.maytark.kinobot

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * «لايف شاشتي»: the captured screen in the app's own view, with a visible indicator that
 * it is being looked at and a stop button. Frames are taken on change, not streamed to a
 * model, and the label says exactly that.
 */
class LiveScreenActivity : AppCompatActivity() {

    private lateinit var preview: ImageView
    private lateinit var indicator: TextView
    private lateinit var emptyNote: TextView
    private lateinit var ocrView: TextView
    private lateinit var caption: TextView
    private lateinit var btnStop: MaterialButton
    private lateinit var btnConsent: MaterialButton

    private val consentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) {
                val ok = ScreenCaptureFlow.startWith(this, result.resultCode, data)
                if (!ok) showProblem("مش قادر أبدأ تصوير الشاشة على الجهاز ده")
            } else {
                showProblem("محتاج موافقتك على تصوير الشاشة عشان أقدر أشوفها")
            }
            refreshControls()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_live_screen)
        preview = findViewById(R.id.livePreview)
        indicator = findViewById(R.id.liveIndicator)
        emptyNote = findViewById(R.id.liveEmpty)
        ocrView = findViewById(R.id.liveOcr)
        caption = findViewById(R.id.liveCaption)
        btnStop = findViewById(R.id.btnLiveStop)
        btnConsent = findViewById(R.id.btnLiveConsent)

        btnStop.setOnClickListener {
            ScreenCaptureService.stop(this)
            finish()
        }
        btnConsent.setOnClickListener { askConsent() }

        refreshControls()
        if (!ScreenCaptureService.running) askConsent()
        startLoops()
    }

    private fun askConsent() {
        val intent = ScreenCaptureFlow.consentIntent(this)
        if (intent == null) {
            showProblem("الجهاز ده مش بيدعم تصوير الشاشة")
            return
        }
        consentLauncher.launch(intent)
    }

    private fun startLoops() {
        lifecycleScope.launch {
            while (isActive) {
                val running = ScreenCaptureService.running
                val frame = ScreenFrames.get()
                val empty = ScreenFrames.lastEmpty
                if (running && frame != null && !empty) {
                    preview.setImageBitmap(frame)
                    preview.visibility = View.VISIBLE
                    emptyNote.visibility = View.GONE
                } else {
                    preview.visibility = if (frame != null && !empty) View.VISIBLE else View.GONE
                    emptyNote.visibility = View.VISIBLE
                    emptyNote.text = if (running) "مش قادر أشوف الشاشة دي" else "التصوير واقف"
                }
                indicator.text = if (running && frame != null && !empty) "بيشوف شاشتك" else "مش شايف"
                indicator.setTextColor(
                    getColor(if (running && !empty) R.color.accent else R.color.text_secondary)
                )
                if (running && frame != null) {
                    caption.text = "دقة اللقطة: ${ScreenFrames.lastWidth}×${ScreenFrames.lastHeight} • آخر لقطة: " +
                        StepPanel.elapsed(this@LiveScreenActivity, ScreenFrames.ageMs()) + " فاتت"
                }
                delay(500)
            }
        }
        lifecycleScope.launch {
            while (isActive) {
                delay(1000)
                if (!ScreenCaptureService.running) continue
                if (!Settings.get(this@LiveScreenActivity).ocrWhileLive) continue
                val reading = withContext(Dispatchers.Default) {
                    ScreenOcr.read(this@LiveScreenActivity, force = false, liveOpen = true)
                }
                ocrView.text = if (reading.blocked) {
                    reading.note ?: "مش قادر أشوف الشاشة دي"
                } else {
                    ScreenText.forDisplay(reading.text)
                }
            }
        }
    }

    private fun refreshControls() {
        val running = ScreenCaptureService.running
        btnStop.visibility = if (running) View.VISIBLE else View.GONE
        btnConsent.visibility = if (running) View.GONE else View.VISIBLE
        indicator.text = if (running) "بيشوف شاشتك" else "مش شايف"
    }

    private fun showProblem(text: String) {
        emptyNote.visibility = View.VISIBLE
        emptyNote.text = text
    }

    override fun onResume() {
        super.onResume()
        refreshControls()
    }

    companion object {
        fun intent(context: android.content.Context): Intent =
            Intent(context, LiveScreenActivity::class.java)
    }
}
