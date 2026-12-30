package ai.maytark.kinobot

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Draws the step timeline. Teal for work in progress and for success, grey for waiting,
 * red for a failure. Amber belongs to the gate and appears nowhere here.
 */
object StepPanel {

    fun bind(context: Context, container: LinearLayout, steps: List<StepBus.Step>) {
        container.removeAllViews()
        if (steps.isEmpty()) {
            val empty = TextView(context)
            empty.setTextAppearance(R.style.Text_Kino_Caption)
            empty.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            empty.text = "لسه مفيش خطوات. أول ما تكلم كينو، هتشوف هنا هو بيعمل إيه."
            container.addView(empty)
            return
        }
        val now = System.currentTimeMillis()
        for (step in steps) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = android.view.Gravity.CENTER_VERTICAL
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(context, 6)
            row.layoutParams = lp

            val dot = View(context)
            dot.setBackgroundResource(R.drawable.bg_dot)
            dot.backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(context, colour(step))
            )
            val dotLp = LinearLayout.LayoutParams(dp(context, 8), dp(context, 8))
            dotLp.marginEnd = dp(context, 10)
            row.addView(dot, dotLp)

            val label = TextView(context)
            label.setTextAppearance(R.style.Text_Kino_Body)
            label.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            label.textSize = 15f
            label.text = "${StepBus.kindLabel(step.kind)} • ${step.label}"
            row.addView(
                label,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val time = TextView(context)
            time.setTextAppearance(R.style.Text_Kino_Caption)
            time.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (step.running()) R.color.accent else R.color.text_secondary
                )
            )
            time.text = elapsed(step.elapsedMs(now))
            row.addView(time)

            container.addView(row)
        }
    }

    fun elapsed(ms: Long): String {
        if (ms < 1000) return "${ms}م.ث"
        val tenths = (ms + 50) / 100
        val seconds = tenths / 10
        if (seconds < 60) {
            val frac = tenths % 10
            return if (frac == 0L) "${seconds}ث" else "${seconds}.${frac}ث"
        }
        val m = seconds / 60
        val s = seconds % 60
        return "${m}د ${s}ث"
    }

    private fun colour(step: StepBus.Step): Int = when (step.kind) {
        StepBus.Kind.ERROR -> R.color.danger
        StepBus.Kind.RESULT -> R.color.success
        StepBus.Kind.GATE -> R.color.text_secondary
        else -> R.color.accent
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
