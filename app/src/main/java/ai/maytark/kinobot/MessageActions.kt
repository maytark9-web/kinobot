package ai.maytark.kinobot

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/** The row that opens under a message: نسخ / حذف / مشاركة. Built in one place so the render
 *  tests show exactly what the app shows. */
object MessageActions {

    fun build(context: Context, onCopy: () -> Unit, onDelete: () -> Unit, onShare: () -> Unit): View {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.setBackgroundResource(R.drawable.bg_chip)
        val pad = (6 * context.resources.displayMetrics.density).toInt()
        row.setPadding(pad, pad / 3, pad, pad / 3)

        val actions = listOf(
            context.getString(R.string.msg_copy) to onCopy,
            context.getString(R.string.msg_delete) to onDelete,
            context.getString(R.string.msg_share) to onShare
        )
        for ((label, action) in actions) {
            val button = TextView(context)
            button.text = label
            button.setTextColor(ContextCompat.getColor(context, R.color.kb_blue_deep))
            button.textSize = 12f
            val bp = (12 * context.resources.displayMetrics.density).toInt()
            button.setPadding(bp, bp * 2 / 3, bp, bp * 2 / 3)
            ResourcesCompat.getFont(context, R.font.cairo)?.let { button.typeface = it }
            button.setOnClickListener { action() }
            row.addView(button)
        }
        return row
    }
}
