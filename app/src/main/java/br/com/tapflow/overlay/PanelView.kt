package br.com.tapflow.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import br.com.tapflow.data.Settings

/**
 * Pílula flutuante desenhada à mão: 3 botões (▶/⏸, ⏹, olho), contador e arraste.
 * Colapsa em uma bolha de 44 dp depois de alguns segundos parada.
 */
class PanelView(context: Context) : View(context) {

    enum class Action { PLAY_PAUSE, STOP, EYE, LABEL, EXPAND }

    var state: PanelState = PanelState()
        set(value) {
            field = value
            invalidate()
        }

    var collapsed: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
            }
        }

    var onAction: (Action) -> Unit = {}
    var onMove: (Float, Float) -> Unit = { _, _ -> }
    var onLongPress: () -> Unit = {}
    var onAutoCollapse: () -> Unit = {}

    private val density = resources.displayMetrics.density
    private val settings = Settings(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val handler = Handler(Looper.getMainLooper())

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101014.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1f); color = 0x33FFFFFF
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5BD1A6.toInt() }
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDEDF2.toInt(); style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDEDF2.toInt(); textSize = dp(12f); textAlign = Paint.Align.CENTER
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5BD1A6.toInt() }

    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var longFired = false
    private val longRunnable = Runnable { longFired = true; onLongPress() }
    private val collapseRunnable = Runnable { if (!state.running) onAutoCollapse() }

    private fun dp(v: Float): Float = v * density * (settings.panelScale / 100f)

    private val expandedW get() = dp(180f)
    private val expandedH get() = dp(44f)
    private val bubbleSize get() = dp(44f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (collapsed) bubbleSize else expandedW
        val h = if (collapsed) bubbleSize else expandedH
        setMeasuredDimension(
            resolveSize(w.toInt(), widthMeasureSpec),
            resolveSize(h.toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f

        bgPaint.color = if (state.running) 0xF01A2A24.toInt() else 0xE6101014.toInt()
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bgPaint)
        canvas.drawRoundRect(RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), r, r, borderPaint)

        if (collapsed) {
            drawPlayPause(canvas, w / 2f, h / 2f, dp(9f))
            if (state.running) {
                val p = state.index.toFloat() / state.total.coerceAtLeast(1)
                canvas.drawArc(RectF(dp(2f), dp(2f), w - dp(2f), h - dp(2f)), -90f, 360f * p, false,
                    progressPaint.apply { style = Paint.Style.STROKE; strokeWidth = dp(2f) })
            }
            return
        }

        val playCx = dp(22f)
        drawPlayPause(canvas, playCx, h / 2f, dp(8f))

        val stopCx = dp(66f)
        canvas.drawRoundRect(
            RectF(stopCx - dp(6f), h / 2f - dp(6f), stopCx + dp(6f), h / 2f + dp(6f)),
            dp(1.5f), dp(1.5f), fgPaint
        )

        val eyeCx = dp(106f)
        drawEye(canvas, eyeCx, h / 2f, state.pointsVisible)

        if (state.counter.isNotEmpty()) {
            canvas.drawText(state.counter, dp(148f), h / 2f + dp(4.5f), textPaint)
        }

        if (state.running) {
            val inset = dp(6f)
            val barW = w - inset * 2
            val barY = h - dp(2.5f)
            canvas.drawRect(inset, barY, inset + barW, barY + dp(1.6f), trackPaint)
            canvas.drawRect(inset, barY, inset + barW * state.index.coerceAtMost(state.total).toFloat() /
                state.total.coerceAtLeast(1), barY + dp(1.6f), progressPaint)
        }
    }

    private fun drawPlayPause(c: Canvas, cx: Float, cy: Float, s: Float) {
        if (state.running && !state.paused) {
            c.drawRoundRect(RectF(cx - s * 0.55f, cy - s, cx - s * 0.15f, cy + s), s * 0.15f, s * 0.15f, fgPaint)
            c.drawRoundRect(RectF(cx + s * 0.15f, cy - s, cx + s * 0.55f, cy + s), s * 0.15f, s * 0.15f, fgPaint)
        } else {
            val p = Path().apply {
                moveTo(cx - s * 0.5f, cy - s)
                lineTo(cx + s * 0.85f, cy)
                lineTo(cx - s * 0.5f, cy + s)
                close()
            }
            c.drawPath(p, fgPaint)
        }
    }

    private fun drawEye(c: Canvas, cx: Float, cy: Float, visible: Boolean) {
        val rx = dp(8f)
        val ry = dp(4.8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.6f)
            color = if (visible) 0xFFEDEDF2.toInt() else 0xFF6B6B78.toInt()
        }
        c.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), paint)
        c.drawCircle(cx, cy, dp(2.2f), Paint(paint).apply { style = Paint.Style.FILL })
        if (!visible) {
            c.drawLine(cx - rx, cy + ry, cx + rx, cy - ry, paint.apply { color = 0xFF6B6B78.toInt() })
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX; startY = event.rawY
                lastX = startX; lastY = startY
                dragging = false
                longFired = false
                handler.postDelayed(longRunnable, 550)
                resetCollapseTimer()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - startX
                val dy = event.rawY - startY
                if (!dragging && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    dragging = true
                    handler.removeCallbacks(longRunnable)
                }
                if (dragging) {
                    onMove(event.rawX - lastX, event.rawY - lastY)
                    lastX = event.rawX; lastY = event.rawY
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longRunnable)
                resetCollapseTimer()
                if (!dragging) {
                    if (longFired) return true
                    onAction(hit(event.x, event.y))
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longRunnable)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun hit(x: Float, y: Float): Action {
        if (collapsed) return Action.EXPAND
        val dpi = settings.panelScale / 100f
        val px = x / (density * dpi)
        return when {
            px < 44f -> Action.PLAY_PAUSE
            px < 88f -> Action.STOP
            px < 124f -> Action.EYE
            else -> Action.LABEL
        }
    }

    fun expand() {
        collapsed = false
        requestLayout()
    }

    private fun resetCollapseTimer() {
        handler.removeCallbacks(collapseRunnable)
        val delay = settings.autoCollapseMs
        if (delay in 1000..60000) handler.postDelayed(collapseRunnable, delay)
    }

    fun dispose() {
        handler.removeCallbacksAndMessages(null)
    }
}
