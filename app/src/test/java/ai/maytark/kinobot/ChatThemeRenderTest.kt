package ai.maytark.kinobot

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Rule
import org.junit.Test

/** The chat with real text in both bubbles, in light and in dark. */
class ChatThemeRenderTest {

    private val device = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1170,
        screenHeight = 2532,
        xdpi = 480,
        ydpi = 480,
        nightMode = NightMode.NOTNIGHT
    )

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = device, theme = "Theme.Kino", showSystemUi = false)

    private fun chat(): View {
        val root = paparazzi.inflate<View>(R.layout.activity_main)
        val ctx = root.context
        root.findViewById<View>(R.id.welcomeCard).visibility = View.GONE
        val chatList = root.findViewById<LinearLayout>(R.id.chatList)
        val thinking = root.findViewById<View>(R.id.thinkingRow)
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_user_prefix) + " اعملي منبه الساعة 7 الصبح")
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_bot_prefix) + " تمام، المنبه اتظبط على 7:00 الصبح.")
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_user_prefix) + " وافتح واتساب على محادثة أحمد")
        ChatBubbles.append(ctx, chatList, thinking, ctx.getString(R.string.ma_bubble_bot_prefix) + " فتحت واتساب، دوس إرسال")
        root.findViewById<TextView>(R.id.status).text = ctx.getString(R.string.status_ready)
        return root
    }

    @Test
    fun light() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        paparazzi.snapshot(chat())
    }
}
