package ai.maytark.kinobot

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat

/**
 * The one button that matters: a 160dp disc with a soft accent gradient.
 *
 * IDLE       calm, warm, still — never grey.
 * LISTENING  full accent fill plus a breathing pulse ring.
 * THINKING   a thin progress ring rotating on the rim.
 * SPEAKING   a still, evenly lit disc with a fixed ring (no motion at all).
 */
class MicButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(value) {
            if (field == value) return
            field = value
            phase = 0f
            restartAnimator()
            invalidate()
        }

    /** Animation phase 0..1. Exposed so a single frame can be drawn without a running animator. */
    var phase: Float = 0f
        set(value) {
            field = value
            invalidate()
        }

    private val accent = ContextCompat.getColor(context, R.color.accent)
    private val onAccent = ContextCompat.getColor(context, R.color.on_accent)
    private val hairline = ContextCompat.getColor(context, R.color.hairline)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glyph = Path()

    private var animator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    /** The disc is 160dp across; the view is a little larger so the pulse ring has room. */
    private val discRadius: Float
        get() = minOf(width, height) * 0.5f * (160f / 200f)

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.mic_description)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartAnimator()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        restartAnimator()
    }

    private fun restartAnimator() {
        animator?.cancel()
        animator = null
        if (!isAttachedToWindow || visibility != VISIBLE) return
        val duration = when (state) {
            State.LISTENING -> 2200L
            State.THINKING -> 1200L
            else -> return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                phase = it.animatedValue as Float
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = dp(200f).toInt()
        val w = resolveSize(size, widthMeasureSpec)
        val h = resolveSize(size, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = discRadius
        if (r <= 0f) return

        when (state) {
            State.IDLE -> {
                fillPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(withAlpha(accent, 0.22f), withAlpha(accent, 0.05f)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                fillPaint.alpha = 255
                canvas.drawCircle(cx, cy, r, fillPaint)
                ringPaint.color = withAlpha(accent, 0.30f)
                ringPaint.strokeWidth = dp(1.5f)
                canvas.drawCircle(cx, cy, r - dp(0.75f), ringPaint)
                drawGlyph(canvas, cx, cy, r, withAlpha(accent, 0.85f))
            }

            State.LISTENING -> {
                // breathing pulse, two rings half a cycle apart
                for (i in 0..1) {
                    val p = (phase + i * 0.5f) % 1f
                    ringPaint.color = withAlpha(accent, 0.28f * (1f - p))
                    ringPaint.strokeWidth = dp(2f)
                    canvas.drawCircle(cx, cy, r * (1f + 0.34f * p), ringPaint)
                }
                fillPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(accent, withAlpha(accent, 0.72f)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                fillPaint.alpha = 255
                canvas.drawCircle(cx, cy, r, fillPaint)
                drawGlyph(canvas, cx, cy, r, onAccent)
            }

            State.THINKING -> {
                fillPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(withAlpha(accent, 0.30f), withAlpha(accent, 0.14f)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                fillPaint.alpha = 255
                canvas.drawCircle(cx, cy, r, fillPaint)

                ringPaint.color = hairline
                ringPaint.strokeWidth = dp(1.5f)
                canvas.drawCircle(cx, cy, r - dp(1.5f), ringPaint)

                ringPaint.color = accent
                ringPaint.strokeWidth = dp(3f)
                val topLeft = cx - r + dp(1.5f)
                canvas.drawArc(
                    topLeft, cy - r + dp(1.5f),
                    (r - dp(1.5f)) * 2f, (r - dp(1.5f)) * 2f,
                    -90f + phase * 360f, 96f, false, ringPaint
                )
                drawGlyph(canvas, cx, cy, r, withAlpha(accent, 0.92f))
            }

            State.SPEAKING -> {
                fillPaint.shader = RadialGradient(
                    cx, cy, r,
                    intArrayOf(withAlpha(accent, 0.20f), withAlpha(accent, 0.08f)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                fillPaint.alpha = 255
                canvas.drawCircle(cx, cy, r, fillPaint)
                ringPaint.color = withAlpha(accent, 0.45f)
                ringPaint.strokeWidth = dp(2f)
                canvas.drawCircle(cx, cy, r * 1.04f - dp(1f), ringPaint)
                drawGlyph(canvas, cx, cy, r, withAlpha(accent, 0.95f))
            }
        }
    }

    private fun drawGlyph(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val s = r / dp(80f)
        glyphPaint.color = color
        glyphPaint.strokeWidth = dp(2.6f) * s
        glyph.reset()
        val halfW = dp(9f) * s
        val top = cy - dp(26f) * s
        val bottom = cy + dp(4f) * s
        glyph.addRoundRect(
            cx - halfW, top, cx + halfW, bottom,
            halfW, halfW, Path.Direction.CW
        )
        canvas.drawPath(glyph, glyphPaint)

        glyphPaint.strokeWidth = dp(2.2f) * s
        canvas.drawLine(cx, bottom + dp(2f) * s, cx, bottom + dp(12f) * s, glyphPaint)
        canvas.drawLine(
            cx - dp(12f) * s, bottom + dp(12f) * s,
            cx + dp(12f) * s, bottom + dp(12f) * s,
            glyphPaint
        )
    }

    private fun withAlpha(color: Int, fraction: Float): Int {
        val a = (Color.alpha(color) * fraction).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }
}
