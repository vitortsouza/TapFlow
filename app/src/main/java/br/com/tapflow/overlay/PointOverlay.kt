package br.com.tapflow.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.core.Step
import br.com.tapflow.core.StepMover
import br.com.tapflow.core.StepType
import kotlin.math.hypot

/**
 * Camada de pinos: mostra onde cada passo vai acontecer.
 *
 * Em uso normal é NOT_TOUCHABLE. Durante a execução pausada pode entrar em modo
 * edição: fica tocável, destaca os pinos móveis e permite:
 * - tocar num pino para selecionar/desselecionar (arrastar um selecionado move todos os selecionados);
 * - arrastar um pino não selecionado move só ele;
 * - desfazer o último arrasto (pilha de ajustes).
 * Ao soltar, o script é salvo pelo callback [onEdited].
 */
class PointOverlay(
    private val ctx: Context,
    private val onEdited: (Script) -> Unit = {}
) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: PinView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var editable = false

    val isEditable: Boolean get() = editable
    val canUndo: Boolean get() = view?.undoStack?.isNotEmpty() == true
    val selectedCount: Int get() = view?.selected?.size ?: 0
    val movableCount: Int get() = view?.script?.steps?.count { StepMover.isMovable(it) } ?: 0

    fun bind(script: Script, opacityPct: Int, visible: Boolean) {
        val v = view ?: PinView(ctx).also { nv ->
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                Overlays.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            runCatching { wm.addView(nv, p) }
            view = nv
            lp = p
            nv.onMoved = { changed -> onEdited(changed) }
            nv
        }
        if (v.script?.id != script.id) {
            v.selected.clear()
            v.undoStack.clear()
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

    /** Liga/desliga o arrasto dos pinos. Só o Player chama isso com a execução pausada. */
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
        if (!on) v.cancelDrag(clearSelection = true)
        v.invalidate()
    }

    fun undo(): Boolean {
        val v = view ?: return false
        val ok = v.undo()
        if (ok) v.invalidate()
        return ok
    }

    fun selectAll() {
        val v = view ?: return
        v.selectAll()
    }

    fun clearSelection() {
        val v = view ?: return
        v.selected.clear()
        v.invalidate()
    }

    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        lp = null
        editable = false
    }

    private class PinView(ctx: Context) : View(ctx) {

        var script: Script? = null
        var opacity: Float = 0.7f
        var visible: Boolean = true
        var highlighted: Int = -1
        var editMode: Boolean = false
        var dragging: Int = -1
        var onMoved: ((Script) -> Unit)? = null

        val selected = mutableSetOf<Int>()
        val undoStack = ArrayDeque<List<Step>>()

        private var downIndex = -1
        private var dragStartX = 0f
        private var dragStartY = 0f
        private var dragMoved = false
        private var dragIndices: List<Int> = emptyList()
        private var dragBases: List<Step> = emptyList()
        private var dragSnapshot: List<Step>? = null

        private val density = resources.displayMetrics.density
        private fun dp(v: Float) = v * density

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5BD1A6.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(2f); color = 0xFFFFFFFF.toInt()
        }
        private val editRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(1.5f); color = 0xFFFFB74D.toInt()
        }
        private val selRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(3f); color = 0xFF4FC3F7.toInt()
        }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dp(2.5f); color = 0xFF5BD1A6.toInt()
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF101014.toInt(); textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = dp(11f)
        }
        private val hintBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE61A1014.toInt() }
        private val hintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEDEDF2.toInt(); textAlign = Paint.Align.CENTER; textSize = dp(12f)
        }

        private fun screenSize(): Pair<Float, Float> {
            val svc = TapService.instance
            val w = svc?.screenW?.toFloat()?.takeIf { it > 0f } ?: width.toFloat()
            val h = svc?.screenH?.toFloat()?.takeIf { it > 0f } ?: height.toFloat()
            return w to h
        }

        fun selectAll() {
            val s = script ?: return
            selected.clear()
            s.steps.forEachIndexed { i, st -> if (StepMover.isMovable(st)) selected.add(i) }
            invalidate()
        }

        fun cancelDrag(clearSelection: Boolean) {
            dragging = -1
            downIndex = -1
            dragMoved = false
            dragIndices = emptyList()
            dragBases = emptyList()
            dragSnapshot = null
            if (clearSelection) selected.clear()
            invalidate()
        }

        fun undo(): Boolean {
            val s = script ?: return false
            val prev = undoStack.removeLastOrNull() ?: return false
            s.steps.clear()
            s.steps.addAll(prev.map { it.copyDeep() })
            selected.clear()
            onMoved?.invoke(s)
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!visible) return
            val s = script ?: return
            if (width <= 0 || height <= 0) return
            // mesma base do Player: dimensões físicas do display usadas no toque real.
            // O overlay começa em (0,0) da tela, então os pinos ficam alinhados ao toque
            // mesmo se a janela tiver altura diferente em aparelhos com corte/barra.
            val (w, h) = screenSize()
            if (w <= 0f || h <= 0f) return
            val alpha = (opacity * 255).toInt().coerceIn(30, 255)

            s.steps.forEachIndexed { i, step ->
                val cx = step.x * w
                val cy = step.y * h
                val active = i == highlighted || i == dragging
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

                val movable = StepMover.isMovable(step)
                val radius = dp(if (active) 18f else if (editMode && movable) 16f else 13f)
                fill.alpha = alpha
                ring.alpha = alpha
                canvas.drawCircle(cx, cy, radius, fill)
                canvas.drawCircle(cx, cy, radius, ring)

                if (editMode && movable) {
                    editRing.alpha = alpha
                    canvas.drawCircle(cx, cy, radius + dp(7f), editRing)
                    if (i in selected) {
                        selRing.alpha = 255
                        canvas.drawCircle(cx, cy, radius + dp(12f), selRing)
                    }
                }

                label.alpha = alpha
                val text = if (step.type == StepType.WAIT) "w" else "${i + 1}"
                canvas.drawText(text, cx, cy + dp(4f), label)

                if (step.type == StepType.LONG_PRESS) {
                    ring.alpha = alpha / 2
                    canvas.drawCircle(cx, cy, radius + dp(5f), ring)
                }
            }

            if (editMode) {
                val sel = if (selected.isEmpty()) "" else " · ${selected.size} selecionado(s)"
                val msg = "Toque: selecionar · Arraste: mover$sel"
                val wHint = dp(310f)
                val left = (w - wHint) / 2f
                val top = dp(150f)
                canvas.drawRoundRect(RectF(left, top, left + wHint, top + dp(32f)), dp(16f), dp(16f), hintBg)
                canvas.drawText(msg, w / 2f, top + dp(21f), hintText)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!editMode) return false
            val s = script ?: return false
            val (sw, sh) = screenSize()
            if (sw <= 0f || sh <= 0f) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    var best = -1
                    var bestDist = dp(36f)
                    s.steps.forEachIndexed { i, step ->
                        if (!StepMover.isMovable(step)) return@forEachIndexed
                        val d = hypot(event.rawX - step.x * sw, event.rawY - step.y * sh)
                        if (d <= bestDist) {
                            bestDist = d
                            best = i
                        }
                    }
                    if (best < 0) return false
                    downIndex = best
                    dragging = best
                    dragStartX = event.rawX
                    dragStartY = event.rawY
                    dragMoved = false
                    // se o pino tocado está selecionado, move o grupo selecionado
                    val targets = if (best in selected && selected.isNotEmpty()) selected.toList() else listOf(best)
                    dragIndices = targets.filter { it in s.steps.indices && StepMover.isMovable(s.steps[it]) }
                    dragBases = dragIndices.map { s.steps[it].copyDeep() }
                    dragSnapshot = s.steps.map { it.copyDeep() }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragIndices.isEmpty()) return false
                    if (!dragMoved && hypot(event.rawX - dragStartX, event.rawY - dragStartY) > dp(6f)) {
                        dragMoved = true
                    }
                    if (dragMoved) {
                        val targets = dragIndices.mapNotNull { s.steps.getOrNull(it) }
                        if (targets.size == dragBases.size) {
                            StepMover.applyDrag(
                                targets, dragBases,
                                (event.rawX - dragStartX) / sw,
                                (event.rawY - dragStartY) / sh
                            )
                            invalidate()
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragIndices.isEmpty()) return false
                    if (dragMoved) {
                        val snap = dragSnapshot
                        if (snap != null) {
                            undoStack.addLast(snap)
                            while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
                        }
                        onMoved?.invoke(s)
                    } else {
                        // toque sem arrastar alterna a seleção do pino
                        val idx = downIndex
                        if (idx >= 0) {
                            if (idx in selected) selected.remove(idx) else selected.add(idx)
                        }
                    }
                    cancelDrag(clearSelection = false)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragIndices.isEmpty()) return false
                    val snap = dragSnapshot
                    if (snap != null && dragMoved) {
                        s.steps.clear()
                        s.steps.addAll(snap.map { it.copyDeep() })
                    }
                    cancelDrag(clearSelection = false)
                    return true
                }
            }
            return false
        }
    }

    private companion object {
        const val MAX_UNDO = 30
    }
}
