package ai.maytark.kinobot

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/**
 * The primary action: a small blue pill with a mic in it. While it listens it opens up and
 * shows twelve wave bars driven by the real microphone level plus a running mm:ss timer; the
 * mic is replaced by a spinning rounded square. Nothing here is decorative — the bars follow
 * [amplitude] and the timer counts real elapsed time.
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
            startedAt = if (value == State.LISTENING) SystemClock.elapsedRealtime() else 0L
            if (value == State.LISTENING) bars.fill(0f)
            restartAnimator()
            invalidate()
        }

    /** Fires after a three-second hold. The tap that follows is swallowed. */
    var onHold: (() -> Unit)? = null

    /** Real microphone loudness, 0..1, pushed in from the recogniser. */
    var amplitude: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
        }

    /** For a single still frame (renders, tests). The timer is real while the view is live. */
    var elapsedForRender: Long = 0L
        set(value) {
            field = value
            invalidate()
        }

    /** 0..1 while a send is counting down; drawn as a ring so he can see it is about to go. */
    var countdown: Float? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Set for a still frame (renders): the expansion the real animation would have reached. */
    var expansionForRender: Float? = null

    /** Animation phase 0..1, kept so a frame can be drawn without a running animator. */
    var phase: Float = 0f
        set(value) {
            field = value
            invalidate()
        }

    private val accentTop = ContextCompat.getColor(context, R.color.kb_blue_sky)
    private val accentBottom = ContextCompat.getColor(context, R.color.kb_blue_deep)
    private val ink = Color.WHITE

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ink
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ink
    }
    private val squarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ink
    }
    private val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        isAntiAlias = true
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val pill = RectF()
    private val micPath = Path()
    private val bars = FloatArray(BARS)
    private var animator: ValueAnimator? = null
    private var startedAt = 0L
    private var expansion = 0f

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val holdHandler = Handler(Looper.getMainLooper())
    private var holdFired = false
    private val holdRunnable = Runnable {
        holdFired = true
        // A short tick at the moment it triggers, so he knows it took without looking.
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHold?.invoke()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                holdFired = false
                holdHandler.removeCallbacks(holdRunnable)
                holdHandler.postDelayed(holdRunnable, HOLD_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> return true
            MotionEvent.ACTION_UP -> {
                holdHandler.removeCallbacks(holdRunnable)
                // A hold is never also a tap.
                if (!holdFired) performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                holdHandler.removeCallbacks(holdRunnable)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        holdHandler.removeCallbacks(holdRunnable)
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.mic_description)
        // dp() reads density, which is only available here, not at property-init time.
        timerPaint.textSize = dp(12f)
        ResourcesCompat.getFont(context, R.font.cairo)?.let { timerPaint.typeface = it }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartAnimator()
    }

    private fun moving(): Boolean = state == State.LISTENING || state == State.THINKING

    private fun restartAnimator() {
        animator?.cancel()
        animator = null
        if (!isAttachedToWindow || !moving()) {
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { a ->
                phase = a.animatedValue as Float
                if (state == State.LISTENING) smoothBars()
                invalidate()
            }
            start()
        }
    }

    /** Bars chase the live level with a little lag, so they move like a voice and not a spike. */
    private fun smoothBars() {
        for (i in 0 until BARS) {
            val envelope = 0.45f + 0.55f * kotlin.math.abs(
                kotlin.math.sin((phase * 2 * Math.PI + i * 0.55).toFloat())
            )
            val target = (amplitude * envelope).coerceIn(0f, 1f)
            bars[i] += (target - bars[i]) * 0.35f
        }
    }

    /** Fills the bars for one still frame at [level], the same shape the live animation makes. */
    fun seedBarsForRender(level: Float) {
        for (i in 0 until BARS) {
            val envelope = 0.45f + 0.55f * kotlin.math.abs(
                kotlin.math.sin((phase * 2 * Math.PI + i * 0.55).toFloat())
            )
            bars[i] = (level * envelope).coerceIn(0f, 1f)
        }
        invalidate()
    }

    private fun expanded(): Float = when (state) {
        State.LISTENING -> 1f
        State.SPEAKING -> 0.55f
        State.THINKING -> 0f
        State.IDLE -> 0f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val target = expanded()
        expansion = expansionForRender ?: run {
            expansion += (target - expansion) * 0.25f
            if (kotlin.math.abs(target - expansion) < 0.01f) expansion = target
            expansion
        }

        val h = minOf(height.toFloat(), dp(56f))
        val small = h
        val wide = minOf(width.toFloat() - dp(8f), dp(250f))
        val w = small + (wide - small) * expansion
        val cx = width / 2f
        val cy = height / 2f
        pill.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)

        fill.shader = LinearGradient(
            pill.left, pill.top, pill.right, pill.bottom,
            intArrayOf(accentTop, accentBottom), null, Shader.TileMode.CLAMP
        )
        val radius = h / 2f
        canvas.drawRoundRect(pill, radius, radius, fill)

        countdown?.let { left ->
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(3f)
                strokeCap = Paint.Cap.ROUND
                color = ink
            }
            val inset = dp(4f)
            val rect = RectF(pill.left + inset, pill.top + inset, pill.right - inset, pill.bottom - inset)
            canvas.drawArc(rect, -90f, 360f * left.coerceIn(0f, 1f), false, ring)
        }

        when (state) {
            State.IDLE -> drawMic(canvas, cx, cy, h)
            State.THINKING -> drawSpinningSquare(canvas, cx, cy)
            State.LISTENING -> drawListening(canvas, h)
            State.SPEAKING -> drawSpeaking(canvas, h)
        }
    }

    private fun drawMic(canvas: Canvas, cx: Float, cy: Float, h: Float) {
        val s = h * 0.34f
        glyph.strokeWidth = dp(1.9f)
        micPath.reset()
        val bodyW = s * 0.46f
        val bodyTop = cy - s * 0.52f
        val bodyBottom = cy + s * 0.10f
        micPath.addRoundRect(
            RectF(cx - bodyW / 2f, bodyTop, cx + bodyW / 2f, bodyBottom),
            bodyW / 2f, bodyW / 2f, Path.Direction.CW
        )
        canvas.drawPath(micPath, glyph)
        canvas.drawArc(
            RectF(cx - s * 0.36f, cy - s * 0.28f, cx + s * 0.36f, cy + s * 0.40f),
            0f, 180f, false, glyph
        )
        canvas.drawLine(cx, cy + s * 0.40f, cx, cy + s * 0.62f, glyph)
    }

    private fun drawSpinningSquare(canvas: Canvas, cx: Float, cy: Float) {
        val side = dp(14f)
        canvas.save()
        canvas.rotate(phase * 360f, cx, cy)
        val r = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
        canvas.drawRoundRect(r, dp(3f), dp(3f), squarePaint)
        canvas.restore()
    }

    private fun drawListening(canvas: Canvas, h: Float) {
        val left = pill.left + dp(14f)
        drawSpinningSquare(canvas, left + dp(7f), height / 2f)

        val timerText = format(elapsed())
        val timerX = left + dp(24f)
        val baseline = height / 2f - (timerPaint.descent() + timerPaint.ascent()) / 2f
        canvas.drawText(timerText, timerX, baseline, timerPaint)
        val timerW = timerPaint.measureText(timerText)

        val barsLeft = timerX + timerW + dp(10f)
        val barsRight = pill.right - dp(14f)
        val span = (barsRight - barsLeft).coerceAtLeast(dp(24f))
        val step = span / BARS
        val barW = minOf(dp(2.2f), step * 0.5f)
        val maxH = h * 0.52f
        val centerY = height / 2f
        for (i in 0 until BARS) {
            val level = bars[i].coerceIn(0f, 1f)
            val bh = dp(2f) + (maxH - dp(2f)) * level
            val x = barsLeft + step * i + step / 2f
            val r = RectF(x - barW / 2f, centerY - bh / 2f, x + barW / 2f, centerY + bh / 2f)
            canvas.drawRoundRect(r, barW, barW, barPaint)
        }
    }

    private fun drawSpeaking(canvas: Canvas, h: Float) {
        val barsLeft = pill.left + dp(16f)
        val barsRight = pill.right - dp(16f)
        val span = (barsRight - barsLeft).coerceAtLeast(dp(24f))
        val step = span / BARS
        val barW = minOf(dp(2.2f), step * 0.5f)
        val centerY = height / 2f
        for (i in 0 until BARS) {
            val envelope = 0.35f + 0.35f * kotlin.math.abs(
                kotlin.math.sin((i * 0.7).toFloat())
            )
            val bh = dp(2f) + (h * 0.4f) * envelope
            val x = barsLeft + step * i + step / 2f
            canvas.drawRoundRect(
                RectF(x - barW / 2f, centerY - bh / 2f, x + barW / 2f, centerY + bh / 2f),
                barW, barW, barPaint
            )
        }
    }

    private fun elapsed(): Long = if (state == State.LISTENING) {
        val live = if (startedAt > 0L) SystemClock.elapsedRealtime() - startedAt else 0L
        if (live > 0L) live else elapsedForRender
    } else {
        elapsedForRender
    }

    private fun format(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val m = total / 60
        val s = total % 60
        return String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }

    companion object {
        const val BARS = 12
        const val HOLD_MS = 3000L
    }
}
