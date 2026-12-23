package br.com.tapflow.core

/**
 * Move a âncora de um passo (posição normalizada 0..1) preservando o restante:
 * toque/longo mudam só x,y; swipe move o caminho inteiro e mantém o tamanho do gesto.
 */
object StepMover {

    fun isMovable(step: Step): Boolean = when (step.type) {
        StepType.TAP, StepType.LONG_PRESS, StepType.SWIPE -> true
        else -> false
    }

    fun moveAnchor(step: Step, nx: Float, ny: Float): Boolean {
        val x = nx.coerceIn(0f, 1f)
        val y = ny.coerceIn(0f, 1f)
        when (step.type) {
            StepType.TAP, StepType.LONG_PRESS -> {
                step.x = x
                step.y = y
            }
            StepType.SWIPE -> {
                val dx = x - step.x
                val dy = y - step.y
                step.x = x
                step.y = y
                step.x2 = (step.x2 + dx).coerceIn(0f, 1f)
                step.y2 = (step.y2 + dy).coerceIn(0f, 1f)
                translatePath(step.path, dx, dy)
                translatePath(step.path2, dx, dy)
            }
            else -> return false
        }
        return true
    }

    private fun translatePath(path: MutableList<Float>, dx: Float, dy: Float) {
        var i = 0
        while (i + 1 < path.size) {
            path[i] = (path[i] + dx).coerceIn(0f, 1f)
            path[i + 1] = (path[i + 1] + dy).coerceIn(0f, 1f)
            i += 2
        }
    }
}
