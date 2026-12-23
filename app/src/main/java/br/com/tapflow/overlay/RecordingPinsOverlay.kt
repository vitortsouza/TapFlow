package br.com.tapflow.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import br.com.tapflow.access.TapService
import br.com.tapflow.core.StepType
import br.com.tapflow.record.Recorder
import kotlin.math.hypot

/**
 * Pinos dos passos durante a gravação.
 *
 * Em uso normal a janela é NOT_TOUCHABLE (não rouba toque do app).
 * Quando a gravação está pausada, pode entrar em modo edição: fica tocável e
 * permite arrastar cada pino para corrigir a posição do passo no Recorder.
 */
class RecordingPinsOverlay(
    private val svc: TapService,
    private val recorder: Recorder,
    private val onMoved: () -> Unit
) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: PinsView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var editable = false

    fun show(visible: Boolean) {
        if (view != null) {
            setVisible(visible)
            return
        }
        val v = PinsView()
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        if (runCatching { wm.addView(v, p) }.isFailure) return
        view = v
        lp = p
        setVisible(visible)
    }

    fun setVisible(visible: Boolean) {
        view?.let {
            it.visible = visible
            it.invalidate()
        }
    }

    fun setEditable(on: Boolean) {
        editable = on
        val v = view ?: return
        val p = lp ?: return
        p.flags = if (on) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { wm.updateViewLayout(v, p) }
        v.editMode = on
        if (!on) v.dragging = -1
        v.invalidate()
    }

    fun refresh() {
        view?.invalidate()
    }

    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        lp = null
        editable = false
    }

    @SuppressLint("ViewConstructor")
    private inner class PinsView : View(svc) {

        var visible = true
        var editMode = false
        var dragging = -1

        private val density = resources.displayMetrics.density
        private fun dp(v: Float) = v * density

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB74D.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(2f); color = 0xFFFFFFFF.toInt()
        }
        private val editRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(1.5f); color = 0xCCFFB74D.toInt()
        }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(2.5f); color = 0xFFFFB74D.toInt()
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF101014.toInt(); textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = dp(11f)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!visible) return
            val sw = svc.screenW.toFloat()
            val sh = svc.screenH.toFloat()
            if (sw <= 0f || sh <= 0f) return
            val steps = recorder.snapshot()
            val alpha = 230
            steps.forEachIndexed { i, step ->
                if (step.type == StepType.WAIT || step.type == StepType.RUN_SCRIPT ||
                    step.type == StepType.LOOP_START || step.type == StepType.LOOP_END
                ) return@forEachIndexed
                val cx = step.x * sw
                val cy = step.y * sh
                if (step.type == StepType.SWIPE) {
                    line.alpha = 210
                    val path = Path()
                    if (step.path.size >= 4) {
                        var k = 0
                        while (k + 1 < step.path.size) {
                            if (k == 0) path.moveTo(step.path[k] * sw, step.path[k + 1] * sh)
                            else path.lineTo(step.path[k] * sw, step.path[k + 1] * sh)
                            k += 2
                        }
                    } else {
                        path.moveTo(cx, cy)
                        path.lineTo(step.x2 * sw, step.y2 * sh)
                    }
                    canvas.drawPath(path, line)
                }
                val active = i == dragging
                val radius = dp(if (active) 20f else if (editMode) 16f else 12f)
                fill.alpha = alpha
                ring.alpha = alpha
                canvas.drawCircle(cx, cy, radius, fill)
                canvas.drawCircle(cx, cy, radius, ring)
                if (editMode) {
                    editRing.alpha = alpha
                    canvas.drawCircle(cx, cy, radius + dp(7f), editRing)
                }
                if (step.type == StepType.LONG_PRESS) {
                    ring.alpha = alpha / 2
                    canvas.drawCircle(cx, cy, radius + dp(5f), ring)
                }
                label.alpha = alpha
                canvas.drawText("${i + 1}", cx, cy + dp(4f), label)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!editMode) return false
            val sw = svc.screenW.toFloat()
            val sh = svc.screenH.toFloat()
            if (sw <= 0f || sh <= 0f) return false
            val steps = recorder.snapshot()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    var best = -1
                    var bestDist = dp(36f)
                    steps.forEachIndexed { i, step ->
                        if (step.type == StepType.WAIT || step.type == StepType.RUN_SCRIPT ||
                            step.type == StepType.LOOP_START || step.type == StepType.LOOP_END
                        ) return@forEachIndexed
                        val d = hypot(event.rawX - step.x * sw, event.rawY - step.y * sh)
                        if (d <= bestDist) {
                            bestDist = d
                            best = i
                        }
                    }
                    dragging = best
                    if (best >= 0) {
                        parent.requestDisallowInterceptTouchEvent(true)
                        invalidate()
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = dragging
                    if (idx >= 0) {
                        if (recorder.moveStep(idx, event.rawX / sw, event.rawY / sh)) {
                            onMoved()
                            invalidate()
                        }
                        return true
                    }
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging >= 0) {
                        dragging = -1
                        onMoved()
                        invalidate()
                        return true
                    }
                    return false
                }
            }
            return false
        }
    }
}
