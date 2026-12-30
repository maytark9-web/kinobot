package ai.maytark.kinobot

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The new blue home screen, with the mic in both of its real states. */
class HomeBlueRenderTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 2532,
        xdpi = 480,
        ydpi = 480,
        nightMode = NightMode.NOTNIGHT
    )

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = device,
        theme = "Theme.Kino",
        showSystemUi = false
    )

    @Before
    fun lightMode() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
    }

    private fun home(): View {
        val view = paparazzi.inflate<View>(R.layout.activity_main)
        view.findViewById<TextView>(R.id.badge).text = "محلي الأول • متصل • سحابة"
        view.findViewById<TextView>(R.id.status).text = "جاهز"
        ChatBubbles.render(
            view.context, view,
            "أنت: اعملي منبه الساعة 7 الصبح\nكينو: تمام، المنبه اتظبط على 7:00 الصبح."
        )
        return view
    }

    @Test
    fun homeIdle() {
        val view = home()
        val mic = view.findViewById<MicButton>(R.id.btnTalk)
        mic.state = MicButton.State.IDLE
        paparazzi.snapshot(view)
    }

    @Test
    fun homeCountdown() {
        val view = home()
        view.findViewById<TextView>(R.id.status).text = view.context.getString(R.string.ma_sending_in, 2)
        val mic = view.findViewById<MicButton>(R.id.btnTalk)
        mic.state = MicButton.State.LISTENING
        mic.phase = 0.4f
        mic.amplitude = 0.7f
        mic.elapsedForRender = 4000L
        mic.expansionForRender = 1f
        mic.seedBarsForRender(0.7f)
        mic.countdown = 0.66f
        paparazzi.snapshot(view)
    }

    @Test
    fun homeListening() {
        val view = home()
        view.findViewById<TextView>(R.id.status).text = "بتسمع…"
        val mic = view.findViewById<MicButton>(R.id.btnTalk)
        mic.state = MicButton.State.LISTENING
        mic.phase = 0.3f
        mic.amplitude = 0.85f
        mic.elapsedForRender = 7000L
        mic.expansionForRender = 1f
        mic.seedBarsForRender(0.85f)
        paparazzi.snapshot(view)
    }
}
