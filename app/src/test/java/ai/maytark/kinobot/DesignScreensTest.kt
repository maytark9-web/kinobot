package ai.maytark.kinobot

import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Renders the profile and plan screens at phone width so the layout can be looked at. */
class DesignScreensTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 2532,
        xdpi = 480,
        ydpi = 480,
        nightMode = NightMode.NIGHT
    )

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = device, theme = "Theme.Kino", showSystemUi = false)

    @Before
    fun night() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
    }

    @Test
    fun profileScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_profile)
        paparazzi.snapshot(view)
    }

    @Test
    fun plansScreen() {
        val view = paparazzi.inflate<View>(R.layout.activity_plans)
        paparazzi.snapshot(view)
    }
}
