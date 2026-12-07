package br.com.tapflow.record

import android.os.SystemClock
import br.com.tapflow.core.Step
import br.com.tapflow.core.StepType

/**
 * Converte toques brutos em passos com timing real.
 * O atraso de cada passo é medido do fim da ação anterior até o início da próxima,
 * com piso de 40 ms e teto de 30 s para não gerar passos absurdos.
 */
class Recorder(private val screenW: Int, private val screenH: Int) {

    private val steps = mutableListOf<Step>()
    private var lastEnd = 0L
    private var started = false

    val count: Int get() = steps.size

    fun start() {
        steps.clear()
        lastEnd = SystemClock.uptimeMillis()
        started = true
    }

    fun snapshot(): List<Step> = steps.map { it.copyDeep() }

    fun undo(): Boolean {
        if (steps.isEmpty()) return false
        steps.removeAt(steps.size - 1)
        return true
    }

    fun tap(px: Float, py: Float, holdMs: Long, downAt: Long, upAt: Long) {
        val nx = (px / screenW).coerceIn(0f, 1f)
        val ny = (py / screenH).coerceIn(0f, 1f)
        val step = Step(
            type = if (holdMs >= 350L) StepType.LONG_PRESS else StepType.TAP,
            x = nx,
            y = ny,
            holdMs = holdMs.coerceIn(20L, 5000L),
            delayMs = delayFor(downAt)
        )
        steps.add(step)
        lastEnd = upAt
    }

    fun swipe(pointsPx: List<Pair<Float, Float>>, durationMs: Long, downAt: Long, upAt: Long) {
        if (pointsPx.size < 2) return
        val flat = ArrayList<Float>(pointsPx.size * 2)
        pointsPx.forEach {
            flat.add((it.first / screenW).coerceIn(0f, 1f))
            flat.add((it.second / screenH).coerceIn(0f, 1f))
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
    }

    /** Fim de uma pausa de gravação: o próximo passo não herda o tempo parado. */
    fun markBreak() {
        lastEnd = SystemClock.uptimeMillis()
    }

    fun addWait(ms: Long) {
        val step = Step(type = StepType.WAIT, delayMs = ms.coerceIn(50L, 30000L))
        if (!started) started = true
        steps.add(step)
        lastEnd = SystemClock.uptimeMillis() + step.delayMs
    }

    private fun delayFor(downAt: Long): Long {
        if (!started) {
            started = true
            return 300L
        }
        return (downAt - lastEnd).coerceIn(40L, 30000L)
    }
}
