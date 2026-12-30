package ai.maytark.kinobot

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Rule
import org.junit.Test

/** The transcript with the action row open under one message, in Arabic and in English. */
class ActionRowRenderTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 2532,
        xdpi = 480,
        ydpi = 480,
        nightMode = NightMode.NOTNIGHT
    )

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = device, theme = "Theme.Kino", showSystemUi = false)

    private fun compose(locale: String): View {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        paparazzi.unsafeUpdateConfig(device.copy(locale = locale))
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        val ctx = root.context
        val chatList = root.findViewById<LinearLayout>(R.id.chatList)
        // History exists, so the welcome card is gone.
        root.findViewById<View>(R.id.welcomeCard).visibility = View.GONE
        val thinking = root.findViewById<View>(R.id.thinkingRow)
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_user_prefix) + " اعملي منبه الساعة 7 الصبح")
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_bot_prefix) + " تمام، المنبه اتظبط على 7:00 الصبح.")
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_user_prefix) + " وافتح واتساب")
        // The action row under the last bot answer, as the app shows it.
        val row = MessageActions.build(ctx, onCopy = {}, onDelete = {}, onShare = {})
        val wrapper = LinearLayout(ctx)
        wrapper.orientation = LinearLayout.HORIZONTAL
        wrapper.addView(row)
        chatList.addView(wrapper, chatList.indexOfChild(thinking).coerceAtLeast(chatList.childCount - 1))
        root.findViewById<View>(R.id.status).let {
            (it as android.widget.TextView).text = ctx.getString(R.string.status_ready)
        }
        return root
    }

    @Test
    fun actionsArabic() = paparazzi.snapshot(compose("ar"))

    @Test
    fun actionsEnglish() = paparazzi.snapshot(compose("en"))
}
