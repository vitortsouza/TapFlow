package br.com.tapflow.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.WindowManager
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.core.StepType

/**
 * Camada de pinos: mostra onde cada passo vai acontecer.
 * Nunca recebe toque (FLAG_NOT_TOUCHABLE) e desenha tudo em um único Canvas.
 */
class PointOverlay(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: PinView? = null

    fun bind(script: Script, opacityPct: Int, visible: Boolean) {
        val v = view ?: PinView(ctx).also { nv ->
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                Overlays.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            runCatching { wm.addView(nv, lp) }
            view = nv
            nv
        }
        v.script = script
        v.opacity = opacityPct / 100f
        v.visible = visible
        v.invalidate()
    }

    fun highlight(index: Int) {
        view?.let {
            it.highlighted = index
            it.invalidate()
        }
    }

    fun setVisible(visible: Boolean) {
        view?.let {
            it.visible = visible
            it.invalidate()
        }
    }

    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }

    private class PinView(ctx: Context) : View(ctx) {

        var script: Script? = null
        var opacity: Float = 0.7f
        var visible: Boolean = true
        var highlighted: Int = -1

        private val density = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5BD1A6.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(2f); color = 0xFFFFFFFF.toInt()
        }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(2.5f); color = 0xFF5BD1A6.toInt()
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF101014.toInt(); textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = dp(11f)
        }

        private fun dp(v: Float) = v * density

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!visible) return
            val s = script ?: return
            val fallbackW = width.toFloat()
            val fallbackH = height.toFloat()
            if (fallbackW <= 0f || fallbackH <= 0f) return
            // mesma base do Player: dimensões físicas do display usadas no toque real.
            // O overlay começa em (0,0) da tela, então os pinos ficam alinhados ao toque
            // mesmo se a janela tiver altura diferente em aparelhos com corte/barra.
            val svc = TapService.instance
            val w = svc?.screenW?.toFloat()?.takeIf { it > 0f } ?: fallbackW
            val h = svc?.screenH?.toFloat()?.takeIf { it > 0f } ?: fallbackH
            val alpha = (opacity * 255).toInt().coerceIn(30, 255)

            s.steps.forEachIndexed { i, step ->
                val cx = step.x * w
                val cy = step.y * h
                val active = i == highlighted
                if (step.type == StepType.SWIPE) {
                    line.alpha = (alpha * 0.9f).toInt()
                    val path = Path()
                    if (step.path.size >= 4) {
                        var k = 0
                        while (k + 1 < step.path.size) {
                            if (k == 0) path.moveTo(step.path[k] * w, step.path[k + 1] * h)
                            else path.lineTo(step.path[k] * w, step.path[k + 1] * h)
                            k += 2
                        }
                    } else {
                        path.moveTo(cx, cy)
                        path.lineTo(step.x2 * w, step.y2 * h)
                    }
                    canvas.drawPath(path, line)
                }

                val radius = dp(if (active) 18f else 13f)
                fill.alpha = alpha
                ring.alpha = alpha
                canvas.drawCircle(cx, cy, radius, fill)
                canvas.drawCircle(cx, cy, radius, ring)

                label.alpha = alpha
                val text = if (step.type == StepType.WAIT) "w" else "${i + 1}"
                canvas.drawText(text, cx, cy + dp(4f), label)

                if (step.type == StepType.LONG_PRESS) {
                    ring.alpha = alpha / 2
                    canvas.drawCircle(cx, cy, radius + dp(5f), ring)
                }
            }
        }
    }
}
