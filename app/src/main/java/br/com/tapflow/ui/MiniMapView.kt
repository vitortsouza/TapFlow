package br.com.tapflow.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * Mapa pequeno da tela para posicionar o passo arrastando o pino.
 * Dois pinos para swipe: início (cheio) e fim (vazado).
 */
@SuppressLint("ViewConstructor")
class MiniMapView(ctx: Context) : View(ctx) {

    var startX: Float = 0.5f
    var startY: Float = 0.5f
    var endX: Float = 0.5f
    var endY: Float = 0.5f
    var hasEnd: Boolean = false
    var aspect: Float = 2340f / 1080f
    var onChange: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.2f); color = 0x33FFFFFF
    }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF14141A.toInt() }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(0.6f); color = 0x14FFFFFF
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5BD1A6.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(2f); color = 0xFFFFFFFF.toInt()
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(2f); color = 0x995BD1A6.toInt()
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF101014.toInt(); textSize = dp(10f); textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    }

    private var draggingEnd = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var pinOffsetX = 0f
    private var pinOffsetY = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (w * aspect).toInt().coerceAtMost(MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(w, h)
    }

    private fun area(): RectF {
        val pad = dp(6f)
        var h = height - pad * 2
        var w = h / aspect
        if (w > width - pad * 2) {
            w = width - pad * 2
            h = w * aspect
        }
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        return RectF(left, top, left + w, top + h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val a = area()
        canvas.drawRoundRect(a, dp(10f), dp(10f), bg)
        canvas.drawRoundRect(a, dp(10f), dp(10f), frame)
        // terços
        for (i in 1..2) {
            val x = a.left + a.width() * i / 3f
            val y = a.top + a.height() * i / 3f
            canvas.drawLine(x, a.top, x, a.bottom, grid)
            canvas.drawLine(a.left, y, a.right, y, grid)
        }
        val sx = a.left + startX * a.width()
        val sy = a.top + startY * a.height()
        if (hasEnd) {
            val ex = a.left + endX * a.width()
            val ey = a.top + endY * a.height()
            val p = Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
            canvas.drawPath(p, line)
            canvas.drawCircle(ex, ey, dp(11f), fill)
            canvas.drawCircle(ex, ey, dp(11f), ring)
            canvas.drawText("2", ex, ey + dp(3.5f), text)
        }
        canvas.drawCircle(sx, sy, dp(12f), fill)
        canvas.drawCircle(sx, sy, dp(12f), ring)
        canvas.drawText("1", sx, sy + dp(3.5f), text)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val a = area()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val sx = a.left + startX * a.width()
                val sy = a.top + startY * a.height()
                val ex = a.left + endX * a.width()
                val ey = a.top + endY * a.height()
                val dStart = hypot(event.x - sx, event.y - sy)
                val dEnd = if (hasEnd) hypot(event.x - ex, event.y - ey) else Float.MAX_VALUE
                draggingEnd = hasEnd && dEnd < dStart && dEnd < dp(40f)
                if (!hasEnd || dStart < dp(40f)) draggingEnd = false
                val pinX = if (draggingEnd) ex else sx
                val pinY = if (draggingEnd) ey else sy
                dragStartX = event.x
                dragStartY = event.y
                if (hypot(event.x - pinX, event.y - pinY) < dp(44f)) {
                    pinOffsetX = pinX - event.x
                    pinOffsetY = pinY - event.y
                } else {
                    pinOffsetX = 0f
                    pinOffsetY = 0f
                    apply(event.x, event.y, a)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                apply(event.x + pinOffsetX, event.y + pinOffsetY, a)
                return true
            }
            MotionEvent.ACTION_UP -> {
                onChange?.invoke()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun apply(px: Float, py: Float, a: RectF) {
        val nx = ((px - a.left) / a.width()).coerceIn(0f, 1f)
        val ny = ((py - a.top) / a.height()).coerceIn(0f, 1f)
        if (draggingEnd) {
            endX = nx; endY = ny
        } else {
            startX = nx; startY = ny
        }
        invalidate()
    }
}
