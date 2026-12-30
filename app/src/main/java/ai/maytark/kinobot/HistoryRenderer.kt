package ai.maytark.kinobot

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Draws the history as a timeline: a hairline rail, one dot per turn coloured by its outcome
 * (teal = worked, grey = refused, red = failed), the muted time, what was said and what happened.
 */
object HistoryRenderer {

    fun render(context: Context, container: LinearLayout, entries: List<HistoryStore.Entry>) {
        container.removeAllViews()
        if (entries.isEmpty()) {
            val empty = TextView(context)
            empty.text = context.getString(R.string.history_empty)
            empty.setTextAppearance(R.style.Text_Kino_Body)
            empty.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            container.addView(empty)
            return
        }
        val fmt = SimpleDateFormat("d MMM • h:mm a", Locale("ar", "EG"))
        val inflater = LayoutInflater.from(context)
        entries.forEach { entry ->
            val row = inflater.inflate(R.layout.item_history, container, false)
            row.findViewById<TextView>(R.id.hTime).text = fmt.format(Date(entry.time))
            row.findViewById<TextView>(R.id.hUser).text = entry.user
            row.findViewById<TextView>(R.id.hReply).text = entry.reply

            val dot = row.findViewById<View>(R.id.railDot)
            dot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, dotColor(entry.outcome)))

            val stepsBox = row.findViewById<LinearLayout>(R.id.hSteps)
            if (entry.steps.isEmpty()) {
                stepsBox.visibility = View.GONE
            } else {
                stepsBox.visibility = View.VISIBLE
                for (step in entry.steps) {
                    val tv = TextView(context)
                    tv.setTextAppearance(R.style.Text_Kino_Caption)
                    tv.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    tv.text = step
                    stepsBox.addView(tv)
                }
            }
            container.addView(row)
        }
    }

    fun dotColor(outcome: String): Int = when (outcome) {
        HistoryStore.OUTCOME_OK -> R.color.success
        HistoryStore.OUTCOME_REFUSED -> R.color.text_secondary
        else -> R.color.danger
    }
}
