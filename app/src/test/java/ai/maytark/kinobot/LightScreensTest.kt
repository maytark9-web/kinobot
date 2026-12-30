package ai.maytark.kinobot

import android.view.View
import android.widget.TextView
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Rule
import org.junit.Test

/** The light option, same layouts and same code paths, rendered with the day qualifiers. */
class LightScreensTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1170,
            screenHeight = 2532,
            xdpi = 480,
            ydpi = 480,
            nightMode = NightMode.NOTNIGHT
        ),
        theme = "Theme.Kino",
        showSystemUi = false
    )

    @Test
    fun homeLight() {
        val view = paparazzi.inflate<View>(R.layout.activity_main)
        view.findViewById<TextView>(R.id.badge).text = "محلي الأول • متصل • سحابة"
        view.findViewById<TextView>(R.id.status).text = "جاهز"
        view.findViewById<TextView>(R.id.log).text = "أنت: نوّر الكشاف\n✓ الكشاف نور\nكينو: تمام، الكشاف شغال."
        view.findViewById<MicButton>(R.id.btnTalk).state = MicButton.State.IDLE
        paparazzi.snapshot(view)
    }
}
