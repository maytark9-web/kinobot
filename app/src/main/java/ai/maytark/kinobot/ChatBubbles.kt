package ai.maytark.kinobot

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/**
 * Turns transcript lines into bubbles. Kept out of the activity so a render test can build
 * the same transcript without an Activity.
 */
object ChatBubbles {

    fun append(
        context: Context,
        chatList: LinearLayout,
        thinking: View?,
        line: String,
        onLongPress: ((View, String) -> Unit)? = null
    ) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        val user = context.getString(R.string.ma_bubble_user_prefix)
        val bot = context.getString(R.string.ma_bubble_bot_prefix)
        when {
            trimmed.startsWith(user) ->
                bubble(context, chatList, thinking, trimmed.removePrefix(user).trim(), true, onLongPress)
            trimmed.startsWith(bot) ->
                bubble(context, chatList, thinking, trimmed.removePrefix(bot).trim(), false, onLongPress)
            else -> note(context, chatList, thinking, trimmed)
        }
    }

    /** Replays a whole transcript string, one line per entry. */
    fun render(context: Context, root: View, transcript: String) {
        val chatList = root.findViewById<LinearLayout>(R.id.chatList) ?: return
        val thinking = root.findViewById<View>(R.id.thinkingRow)
        for (line in transcript.split("\n")) append(context, chatList, thinking, line)
    }

    private fun bubble(
        context: Context,
        chatList: LinearLayout,
        thinking: View?,
        text: String,
        user: Boolean,
        onLongPress: ((View, String) -> Unit)? = null
    ) {
        if (text.isBlank()) return
        val tv = TextView(context)
        tv.text = text
        // Fixed colours, not theme ones: the bubble keeps its own background in both themes.
        tv.setTextColor(ContextCompat.getColor(context, if (user) R.color.kb_user_text else R.color.kb_bot_text))
        tv.textSize = 14f
        tv.setLineSpacing(0f, 1.12f)
        tv.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
        tv.maxWidth = (context.resources.displayMetrics.widthPixels * 0.78f).toInt()
        tv.background = ContextCompat.getDrawable(
            context,
            if (user) R.drawable.bg_user_bubble else R.drawable.bg_bot_bubble
        )
        ResourcesCompat.getFont(context, R.font.cairo)?.let { tv.typeface = it }

        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(context, 3), 0, dp(context, 3))
        row.gravity = if (user) Gravity.END else Gravity.START
        row.addView(tv)
        row.tag = text
        if (onLongPress != null) {
            tv.setOnLongClickListener { v ->
                onLongPress(v, text)
                true
            }
        }
        insert(chatList, thinking, row)
    }

    private fun note(context: Context, chatList: LinearLayout, thinking: View?, text: String) {
        val tv = TextView(context)
        tv.text = text
        tv.setTextColor(ContextCompat.getColor(context, R.color.kb_note))
        tv.textSize = 12f
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 6))
        ResourcesCompat.getFont(context, R.font.cairo)?.let { tv.typeface = it }
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_HORIZONTAL
        row.addView(tv)
        insert(chatList, thinking, row)
    }

    /** Bubbles go above the thinking row, which always stays last. */
    private fun insert(chatList: LinearLayout, thinking: View?, view: View) {
        val index = if (thinking == null) -1 else chatList.indexOfChild(thinking)
        if (index >= 0) chatList.addView(view, index) else chatList.addView(view)
    }

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
}
