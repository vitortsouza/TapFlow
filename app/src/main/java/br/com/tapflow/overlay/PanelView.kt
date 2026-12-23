package br.com.tapflow.overlay

import android.content.Context
import android.graphics.Canvas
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
 * Pílula flutuante desenhada à mão: ▶/⏸ gravar ⏹ olho ✕, contador e arraste.
 * Colapsa em uma bolha de 44 dp depois de alguns segundos parada.
 */
class PanelView(context: Context) : View(context) {

    enum class Action { PLAY_PAUSE, RECORD, STOP, EYE, CLOSE, COLLAPSE, LABEL, EXPAND }

    var state: PanelState = PanelState()
        set(value) {
            field = value
            invalidate()
            a11y.notifyChanged()
        }

    var collapsed: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
                invalidate()
                a11y.notifyChanged()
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
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDEDF2.toInt(); style = Paint.Style.FILL
    }
    private val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6B6B78.toInt() }
    private val recordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.6f); color = 0xFFFF5C5C.toInt()
    }
    private val recordDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5C5C.toInt() }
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

    private val a11y = CanvasActionsHelper(this) { a11yActions() }

    init {
        accessibilityDelegate = a11y
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun rectAround(cx: Float, cy: Float, half: Float): android.graphics.Rect =
        android.graphics.Rect((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())

    private fun a11yActions(): List<CanvasAction> {
        if (collapsed) {
            return listOf(
                CanvasAction("Expandir painel do TapFlow", android.graphics.Rect(0, 0, width, height)) {
                    onAction(Action.EXPAND)
                }
            )
        }
        val out = ArrayList<CanvasAction>()
        val half = dp(19f)
        val runLabel = if (state.running && !state.paused) "Pausar execução" else "Executar"
        val eyeLabel = if (state.pointsVisible) "Ocultar cliques" else "Mostrar cliques"
        if (vertical) {
            val cx = width / 2f
            out.add(CanvasAction(runLabel, rectAround(cx, playY, half)) { onAction(Action.PLAY_PAUSE) })
            out.add(CanvasAction("Gravar", rectAround(cx, recordY, half)) { onAction(Action.RECORD) })
            out.add(CanvasAction("Parar execução", rectAround(cx, stopY, half)) { onAction(Action.STOP) })
            out.add(CanvasAction(eyeLabel, rectAround(cx, eyeY, half)) { onAction(Action.EYE) })
            out.add(CanvasAction("Fechar painel", rectAround(cx, closeY, half)) { onAction(Action.CLOSE) })
            out.add(CanvasAction("Recolher painel", rectAround(cx, collapseY, half)) { onAction(Action.COLLAPSE) })
        } else {
            val cy = height / 2f
            out.add(CanvasAction(runLabel, rectAround(playX, cy, half)) { onAction(Action.PLAY_PAUSE) })
            out.add(CanvasAction("Gravar", rectAround(recordX, cy, half)) { onAction(Action.RECORD) })
            out.add(CanvasAction("Parar execução", rectAround(stopX, cy, half)) { onAction(Action.STOP) })
            out.add(CanvasAction(eyeLabel, rectAround(eyeX, cy, half)) { onAction(Action.EYE) })
            out.add(CanvasAction("Fechar painel", rectAround(closeX, cy, half)) { onAction(Action.CLOSE) })
            out.add(CanvasAction("Recolher painel", rectAround(collapseX, cy, half)) { onAction(Action.COLLAPSE) })
        }
        return out
    }
    private val collapseRunnable = Runnable { if (!state.running) onAutoCollapse() }

    private fun dp(v: Float): Float = v * density * (settings.panelScale / 100f)

    private val vertical get() = settings.panelVertical

    // 48 dp de altura: alvo mínimo recomendado para toque
    private val expandedLong get() = dp(252f)
    private val expandedShort get() = dp(48f)
    private val expandedW get() = if (vertical) expandedShort else expandedLong
    private val expandedH get() = if (vertical) expandedLong else expandedShort
    private val bubbleSize get() = expandedShort

    // posições verticais (espelham as horizontais)
    private val playY get() = dp(20f)
    private val recordY get() = dp(58f)
    private val stopY get() = dp(96f)
    private val eyeY get() = dp(134f)
    private val closeY get() = dp(172f)
    private val collapseY get() = dp(206f)
    private val counterY get() = dp(232f)

    /** Centros horizontais dos botões, em dp escalado. */
    private val playX get() = dp(20f)
    private val recordX get() = dp(58f)
    private val stopX get() = dp(96f)
    private val eyeX get() = dp(134f)
    private val closeX get() = dp(172f)
    private val counterX get() = dp(232f)
    private val collapseX get() = dp(206f)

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
        val r = (if (vertical) w else h) / 2f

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

        if (vertical) {
            val cx = w / 2f
            drawPlayPause(canvas, cx, playY, dp(8f))
            drawRecord(canvas, cx, recordY)
            canvas.drawRoundRect(
                RectF(cx - dp(6f), stopY - dp(6f), cx + dp(6f), stopY + dp(6f)),
                dp(1.5f), dp(1.5f), fgPaint
            )
            drawEye(canvas, cx, eyeY, state.pointsVisible)
            drawClose(canvas, cx, closeY)

            val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(1.6f)
                color = 0xFF8E8E9C.toInt()
            }
            canvas.drawLine(cx - dp(5f), collapseY - dp(2f), cx, collapseY + dp(4f), cp)
            canvas.drawLine(cx, collapseY + dp(4f), cx + dp(5f), collapseY - dp(2f), cp)

            if (state.counter.isNotEmpty()) {
                canvas.save()
                canvas.rotate(90f, cx, counterY)
                textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(state.counter, cx, counterY + dp(4.5f), textPaint)
                canvas.restore()
            }

            if (state.running) {
                val inset = dp(6f)
                val barH = h - inset * 2
                val barX = w - dp(2.5f)
                canvas.drawRect(barX, inset, barX + dp(1.6f), inset + barH, trackPaint)
                canvas.drawRect(barX, inset, barX + dp(1.6f),
                    inset + barH * state.index.coerceAtMost(state.total).toFloat() /
                        state.total.coerceAtLeast(1), progressPaint)
            }
            return
        }

        val cy = h / 2f
        drawPlayPause(canvas, playX, cy, dp(8f))
        drawRecord(canvas, recordX, cy)

        canvas.drawRoundRect(
            RectF(stopX - dp(6f), cy - dp(6f), stopX + dp(6f), cy + dp(6f)),
            dp(1.5f), dp(1.5f), fgPaint
        )

        drawEye(canvas, eyeX, cy, state.pointsVisible)
        drawClose(canvas, closeX, cy)

        // botão recolher (manual)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.6f)
            color = 0xFF8E8E9C.toInt()
        }
        canvas.drawLine(collapseX - dp(5f), cy - dp(2f), collapseX, cy + dp(4f), cp)
        canvas.drawLine(collapseX, cy + dp(4f), collapseX + dp(5f), cy - dp(2f), cp)

        if (state.counter.isNotEmpty()) {
            canvas.drawText(state.counter, counterX, cy + dp(4.5f), textPaint)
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

    private fun drawRecord(c: Canvas, cx: Float, cy: Float) {
        val r = dp(6.2f)
        val paint = Paint(recordPaint)
        c.drawCircle(cx, cy, r, paint)
        c.drawCircle(cx, cy, dp(2.8f), recordDotPaint)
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

    private fun drawClose(c: Canvas, cx: Float, cy: Float) {
        val s = dp(5f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.6f)
            color = 0xFF8E8E9C.toInt()
        }
        c.drawLine(cx - s, cy - s, cx + s, cy + s, paint)
        c.drawLine(cx - s, cy + s, cx + s, cy - s, paint)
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
                } else if (longFired) {
                    // toque depois do long press: só arrasta o painel
                    onMove(event.rawX - startX, event.rawY - startY)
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
        val pos = if (vertical) y else x
        val px = pos / (density * dpi)
        return when {
            px < 39f -> Action.PLAY_PAUSE
            px < 77f -> Action.RECORD
            px < 115f -> Action.STOP
            px < 153f -> Action.EYE
            px < 194f -> Action.CLOSE
            else -> Action.COLLAPSE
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
