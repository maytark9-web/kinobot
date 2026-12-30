package ai.maytark.kinobot

import android.view.View
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The wake-word section with a tall window, so the whole block is visible in one render. */
class SettingsWakeRenderTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 4400,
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
    fun wakeSection() {
        val view = paparazzi.inflate<View>(R.layout.activity_settings)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(device.screenWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(device.screenHeight, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        (view as? ScrollView)?.scrollTo(0, 1500)
        paparazzi.snapshot(view)
    }
}
