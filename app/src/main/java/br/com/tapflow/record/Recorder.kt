package br.com.tapflow.record

import android.os.SystemClock
import br.com.tapflow.core.Step
import br.com.tapflow.core.StepType
import br.com.tapflow.data.TapLog
import kotlin.math.hypot

/**
 * Converte toques brutos em passos com timing real.
 * O atraso de cada passo é medido do fim da ação anterior até o início da próxima,
 * com piso de 40 ms e teto de 30 s para não gerar passos absurdos.
 *
 * O tamanho da tela é lido na hora de cada conversão (não é fixado na criação):
 * se a orientação mudar no meio da gravação, as coordenadas continuam corretas.
 *
 * Toques praticamente idênticos logo depois do anterior são descartados: é a segunda
 * rede contra o eco do gesto reenviado (o overlay já filtra, mas se o eco escapar por
 * um frame ele não vira passo duplicado).
 */
class Recorder(
    private val screenSize: () -> Pair<Int, Int>,
    private val clock: () -> Long = { SystemClock.uptimeMillis() }
) {

    private val steps = mutableListOf<Step>()
    private var lastEnd = 0L
    private var started = false

    private var lastTapX = Float.NaN
    private var lastTapY = Float.NaN
    private var lastTapUpAt = 0L

    private val screenW: Int get() = screenSize().first.coerceAtLeast(1)
    private val screenH: Int get() = screenSize().second.coerceAtLeast(1)

    val count: Int get() = steps.size

    fun start() {
        steps.clear()
        lastEnd = clock()
        started = true
        lastTapX = Float.NaN
        lastTapY = Float.NaN
        lastTapUpAt = 0L
    }

    fun snapshot(): List<Step> = steps.map { it.copyDeep() }

    fun undo(): Boolean {
        if (steps.isEmpty()) return false
        steps.removeAt(steps.size - 1)
        return true
    }

    /** Move um passo gravado (coordenadas normalizadas). Usado no ajuste de pinos. */
    fun moveStep(index: Int, nx: Float, ny: Float): Boolean {
        val step = steps.getOrNull(index) ?: return false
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
        // toque movido não é eco do anterior
        lastTapX = Float.NaN
        lastTapY = Float.NaN
        lastTapUpAt = 0L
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

    fun tap(px: Float, py: Float, holdMs: Long, downAt: Long, upAt: Long) {
        val nx = (px / screenW).coerceIn(0f, 1f)
        val ny = (py / screenH).coerceIn(0f, 1f)
        if (isRepeatOfLast(nx, ny, downAt)) {
            TapLog.d("Record", "toque repetido descartado (${px.toInt()},${py.toInt()})")
            return
        }
        val step = Step(
            type = if (holdMs >= 350L) StepType.LONG_PRESS else StepType.TAP,
            x = nx,
            y = ny,
            holdMs = holdMs.coerceIn(20L, 5000L),
            delayMs = delayFor(downAt)
        )
        steps.add(step)
        lastEnd = upAt
        lastTapX = nx
        lastTapY = ny
        lastTapUpAt = upAt
    }

    /** Toque no mesmo ponto, logo depois do anterior: eco do gesto reenviado. */
    private fun isRepeatOfLast(nx: Float, ny: Float, downAt: Long): Boolean {
        if (lastTapX.isNaN() || lastTapUpAt <= 0L) return false
        val gap = downAt - lastTapUpAt
        if (gap < 0L || gap > DEDUPE_WINDOW_MS) return false
        val dx = (nx - lastTapX) * screenW
        val dy = (ny - lastTapY) * screenH
        return hypot(dx, dy) <= DEDUPE_SLOP_PX
    }

    fun swipe(pointsPx: List<Pair<Float, Float>>, durationMs: Long, downAt: Long, upAt: Long) {
        if (pointsPx.size < 2) return
        val w = screenW
        val h = screenH
        val flat = ArrayList<Float>(pointsPx.size * 2)
        pointsPx.forEach {
            flat.add((it.first / w).coerceIn(0f, 1f))
            flat.add((it.second / h).coerceIn(0f, 1f))
        }
        val step = Step(
            type = StepType.SWIPE,
            x = flat[0],
            y = flat[1],
            x2 = flat[flat.size - 2],
            y2 = flat[flat.size - 1],
            durationMs = durationMs.coerceIn(40L, 5000L),
            delayMs = delayFor(downAt),
            path = flat
        )
        steps.add(step)
        lastEnd = upAt
        // um swipe quebra a sequência: o próximo toque não é eco do anterior
        lastTapX = Float.NaN
        lastTapY = Float.NaN
        lastTapUpAt = 0L
    }

    /** Fim de uma pausa de gravação: o próximo passo não herda o tempo parado. */
    fun markBreak() {
        lastEnd = clock()
    }

    fun addWait(ms: Long) {
        val step = Step(type = StepType.WAIT, delayMs = ms.coerceIn(50L, 30000L))
        if (!started) started = true
        steps.add(step)
        lastEnd = clock() + step.delayMs
    }

    private fun delayFor(downAt: Long): Long {
        if (!started) {
            started = true
            return 300L
        }
        return (downAt - lastEnd).coerceIn(40L, 30000L)
    }

    private companion object {
        /** Janela em que um segundo toque é tratado como repetição. */
        const val DEDUPE_WINDOW_MS = 120L
        /** Distância (px) abaixo da qual o toque é o mesmo ponto. */
        const val DEDUPE_SLOP_PX = 3f
    }
}
