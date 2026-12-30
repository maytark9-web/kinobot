package ai.maytark.kinobot

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Renders the screens the upgrade added, through layoutlib, so their layout can be looked at
 * without a phone: the single home screen, the settings sheet, the voice chooser and the
 * in-call panel.
 */
class UpgradeScreensTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 2532,
        xdpi = 480,
        ydpi = 480,
        nightMode = NightMode.NIGHT
    )

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = device,
        theme = "Theme.Kino",
        showSystemUi = false
    )

    @Before
    fun nightMode() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
    }

    @Test
    fun homeScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_main)
        view.findViewById<TextView>(R.id.badge).text = "محلي الأول • متصل • سحابة"
        view.findViewById<TextView>(R.id.status).text = "جاهز"
        ChatBubbles.render(
            view.context, view,
            "أنت: افتح واتساب\nكينو: فتحت واتساب\nأنت: اقرا الشاشه\nكينو: الشاشة فيها رسالة من أحمد"
        )
        view.findViewById<MicButton>(R.id.btnTalk).state = MicButton.State.IDLE
        view.findViewById<MicButton>(R.id.btnTalk).phase = 0.32f
        paparazzi.snapshot(view)
    }

    @Test
    fun settingsSheet() {
        val view = paparazzi.inflate<View>(R.layout.sheet_settings)
        view.findViewById<TextView>(R.id.tvToolCount).text =
            "الأدوات: 24 • 9 منها بتسألك قبل ما تنفذ"
        paparazzi.snapshot(view)
    }

    @Test
    fun voiceScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_voice)
        view.findViewById<TextView>(R.id.tvSelectedVoice).text = "الصوت المختار: ar-eg-x-egf-local"
        view.findViewById<TextView>(R.id.tvEngineState).text = "المحرك جاهز • الصوت الافتراضي: ar-eg-x-egf-local"
        val list = view.findViewById<LinearLayout>(R.id.voiceList)
        for ((name, tag) in listOf(
            "ar-eg-x-egf-local" to "ar-EG • جودة 400",
            "ar-eg-x-egh-local" to "ar-EG • جودة 300",
            "en-us-x-sfg-local" to "en-US • جودة 400"
        )) {
            val row = LinearLayout(view.context)
            row.orientation = LinearLayout.VERTICAL
            val nameView = TextView(view.context)
            nameView.text = name
            nameView.textSize = 16f
            nameView.setTextColor(view.context.getColor(R.color.text_primary))
            row.addView(nameView)
            val sub = TextView(view.context)
            sub.text = tag
            sub.textSize = 12f
            sub.setTextColor(view.context.getColor(R.color.text_secondary))
            row.addView(sub)
            list.addView(row)
        }
        paparazzi.snapshot(view)
    }

    @Test
    fun inCallPanel() {
        val view = paparazzi.inflate<View>(R.layout.activity_incall)
        view.findViewById<TextView>(R.id.tvTranscript).text =
            "الو، معاك مين؟\nأنا محمد، بخصوص الشغل\nاستنى لحظة"
        view.findViewById<TextView>(R.id.tvInCallState).text = "بيسمع…"
        paparazzi.snapshot(view)
    }
}
