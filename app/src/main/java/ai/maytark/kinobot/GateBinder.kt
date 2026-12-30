package ai.maytark.kinobot

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat

/**
 * Fills the gate card with the exact tool call: a label and its value for every argument,
 * inside the bordered block, so what the user approves is what will run.
 */
object GateBinder {

    fun bind(context: Context, action: TextView, args: LinearLayout, request: GateRequest) {
        action.text = request.title
        args.removeAllViews()
        for (line in request.lines) {
            val cut = line.indexOf(':')
            if (cut > 0) {
                val label = TextView(context)
                TextViewCompat.setTextAppearance(label, R.style.Text_Kino_Caption)
                label.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                label.text = line.substring(0, cut).trim()
                args.addView(label)

                val value = TextView(context)
                TextViewCompat.setTextAppearance(value, R.style.Text_Kino_Body)
                value.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                value.text = line.substring(cut + 1).trim()
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                lp.bottomMargin = (10 * context.resources.displayMetrics.density).toInt()
                value.layoutParams = lp
                args.addView(value)
            } else {
                val value = TextView(context)
                TextViewCompat.setTextAppearance(value, R.style.Text_Kino_Body)
                value.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                value.text = line
                args.addView(value)
            }
        }
    }
}
