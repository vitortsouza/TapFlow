package br.com.tapflow.core

import kotlin.math.min

/**
 * Move âncoras de passos em coordenadas normalizadas (0..1).
 *
 * - Toque/toque longo: só x,y.
 * - Swipe: move âncora, fim e caminhos juntos, mantendo o tamanho do gesto.
 * - Vários passos: aplica o mesmo deslocamento a todos, limitado para que nenhum
 *   passo saia da tela.
 */
object StepMover {

    fun isMovable(step: Step): Boolean = when (step.type) {
        StepType.TAP, StepType.LONG_PRESS, StepType.SWIPE -> true
        else -> false
    }

    /** Move a âncora do passo para (nx, ny) normalizado, limitado à tela. */
    fun moveAnchor(step: Step, nx: Float, ny: Float): Boolean {
        if (!isMovable(step)) return false
        val x = nx.coerceIn(0f, 1f)
        val y = ny.coerceIn(0f, 1f)
        return applyDrag(listOf(step), listOf(step.copyDeep()), x - step.x, y - step.y)
    }

    /** Aplica o mesmo deslocamento a todos os passos móveis da lista. */
    fun moveBy(steps: List<Step>, dx: Float, dy: Float): Boolean {
        val movable = steps.filter(::isMovable)
        if (movable.isEmpty()) return false
        return applyDrag(movable, movable.map { it.copyDeep() }, dx, dy)
    }

    /**
     * Aplica um arrasto: [current] e [originals] são listas paralelas. Cada passo
     * atual recebe as coordenadas do original mais o deslocamento (dx, dy), com o
     * deslocamento limitado para o conjunto inteiro caber em 0..1.
     * Devolve true se houve movimento.
     */
    fun applyDrag(current: List<Step>, originals: List<Step>, dx: Float, dy: Float): Boolean {
        val pairs = ArrayList<Pair<Step, Step>>(current.size)
        for (i in current.indices) {
            val orig = originals.getOrNull(i) ?: continue
            val cur = current[i]
            if (isMovable(cur) && isMovable(orig)) pairs.add(cur to orig)
        }
        if (pairs.isEmpty()) return false

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        fun add(x: Float, y: Float) {
            minX = min(minX, x); maxX = maxOf(maxX, x)
            minY = min(minY, y); maxY = maxOf(maxY, y)
        }
        for ((_, o) in pairs) {
            add(o.x, o.y)
            if (o.type == StepType.SWIPE) {
                add(o.x2, o.y2)
                var k = 0
                while (k + 1 < o.path.size) { add(o.path[k], o.path[k + 1]); k += 2 }
                k = 0
                while (k + 1 < o.path2.size) { add(o.path2[k], o.path2[k + 1]); k += 2 }
            }
        }
        val ddx = dx.coerceIn(-minX, 1f - maxX)
        val ddy = dy.coerceIn(-minY, 1f - maxY)
        if (ddx == 0f && ddy == 0f) return false

        for ((cur, orig) in pairs) {
            cur.x = (orig.x + ddx).coerceIn(0f, 1f)
            cur.y = (orig.y + ddy).coerceIn(0f, 1f)
            if (orig.type == StepType.SWIPE) {
                cur.x2 = (orig.x2 + ddx).coerceIn(0f, 1f)
                cur.y2 = (orig.y2 + ddy).coerceIn(0f, 1f)
                cur.path = offsetPath(orig.path, ddx, ddy)
                cur.path2 = offsetPath(orig.path2, ddx, ddy)
            }
        }
        return true
    }

    private fun offsetPath(path: List<Float>, dx: Float, dy: Float): MutableList<Float> {
        val out = ArrayList<Float>(path.size)
        var i = 0
        while (i + 1 < path.size) {
            out.add((path[i] + dx).coerceIn(0f, 1f))
            out.add((path[i + 1] + dy).coerceIn(0f, 1f))
            i += 2
        }
        return out
    }
}
