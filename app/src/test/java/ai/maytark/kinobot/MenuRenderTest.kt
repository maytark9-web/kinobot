package ai.maytark.kinobot

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Rule
import org.junit.Test

/** The account menu open, in Arabic and in English, composed over the real home screen. */
class MenuRenderTest {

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

    private fun compose(withPhoto: Boolean = false): View {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        root.findViewById<TextView>(R.id.status).text =
            root.context.getString(R.string.status_ready)
        val menu = paparazzi.inflate<View>(R.layout.menu_account)
        if (withPhoto) {
            menu.findViewById<View>(R.id.menuResetAvatar).visibility = View.VISIBLE
        }
        // Measure first so the panel can sit exactly where the runtime puts it: just under
        // the whole header, not under the avatar (which would cover the status line).
        val dm = menu.context.resources.displayMetrics.density
        val widthSpec = View.MeasureSpec.makeMeasureSpec(root.context.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(root.context.resources.displayMetrics.heightPixels, View.MeasureSpec.AT_MOST)
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val header = root.findViewById<View>(R.id.headerBar)
        val headerBottom = if (header != null) header.bottom else (dm * 80).toInt()
        val lp = FrameLayout.LayoutParams(
            (dm * 248).toInt(),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            topMargin = headerBottom + (dm * 2).toInt()
            leftMargin = (dm * 8).toInt()
        }
        (root as FrameLayout).addView(menu, lp)
        return root
    }

    @Test
    fun menuArabic() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "ar"))
        paparazzi.snapshot(compose())
    }

    @Test
    fun controlRestrictedArabic() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "ar", nightMode = NightMode.NIGHT))
        val view = paparazzi.inflate<View>(R.layout.activity_control)
        view.findViewById<View>(R.id.fcRestrictedCard).visibility = View.VISIBLE
        paparazzi.snapshot(view)
    }

    @Test
    fun controlRestrictedEnglish() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "en", nightMode = NightMode.NIGHT))
        val view = paparazzi.inflate<View>(R.layout.activity_control)
        view.findViewById<View>(R.id.fcRestrictedCard).visibility = View.VISIBLE
        paparazzi.snapshot(view)
    }

    @Test
    fun settingsArabic() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "ar"))
        paparazzi.snapshot(paparazzi.inflate<View>(R.layout.activity_settings))
    }

    @Test
    fun settingsEnglish() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "en"))
        paparazzi.snapshot(paparazzi.inflate<View>(R.layout.activity_settings))
    }

    @Test
    fun helpArabic() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "ar"))
        paparazzi.snapshot(paparazzi.inflate<View>(R.layout.activity_help))
    }

    @Test
    fun helpEnglish() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "en"))
        paparazzi.snapshot(paparazzi.inflate<View>(R.layout.activity_help))
    }

    @Test
    fun menuEnglish() {
        paparazzi.unsafeUpdateConfig(device.copy(locale = "en"))
        paparazzi.snapshot(compose())
    }
}
