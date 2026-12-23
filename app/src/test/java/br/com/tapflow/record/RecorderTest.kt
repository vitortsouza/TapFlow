package br.com.tapflow.record

import br.com.tapflow.core.StepType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderTest {

    private var now = 1_000L
    private fun newRecorder(w: Int = 1000, h: Int = 2000) =
        Recorder(screenSize = { w to h }, clock = { now })

    @Test
    fun toqueEhNormalizadoNaPosicaoDoPontoSalvo() {
        val r = newRecorder()
        r.start()
        r.tap(250f, 500f, holdMs = 40L, downAt = 1_000L, upAt = 1_040L)
        val step = r.snapshot().single()
        assertEquals(StepType.TAP, step.type)
        assertEquals(0.25f, step.x, 0.0001f)
        assertEquals(0.25f, step.y, 0.0001f)
        // o primeiro passo apos start() recebe o piso de 40 ms
        assertEquals(40L, step.delayMs)
        assertEquals(40L, step.holdMs)
    }

    @Test
    fun toqueLongoEhClassificadoPelaDuracao() {
        val r = newRecorder()
        r.start()
        r.tap(100f, 100f, holdMs = 700L, downAt = 1_000L, upAt = 1_700L)
        assertEquals(StepType.LONG_PRESS, r.snapshot().single().type)
    }

    @Test
    fun toqueRepetidoNoMesmoPontoEmAte120msEhDescartado() {
        val r = newRecorder()
        r.start()
        r.tap(250f, 500f, 40L, 1_000L, 1_040L)
        r.tap(251f, 500f, 40L, 1_050L, 1_090L) // eco: mesmo ponto, 10ms depois
        assertEquals(1, r.count)
        r.tap(600f, 900f, 40L, 1_200L, 1_240L) // outro lugar: entra
        assertEquals(2, r.count)
    }

    @Test
    fun atrasoEntrePassosEhMedidoDoFimAnterior() {
        val r = newRecorder()
        r.start()
        r.tap(100f, 100f, 40L, 1_000L, 1_040L)
        r.tap(500f, 500f, 40L, 1_540L, 1_580L) // 500ms depois do fim
        assertEquals(500L, r.snapshot()[1].delayMs)
    }

    @Test
    fun swipeNormalizaCaminhoEDuracao() {
        val r = newRecorder()
        r.start()
        r.swipe(listOf(100f to 200f, 500f to 1000f, 900f to 1800f), 300L, 1_000L, 1_540L)
        val step = r.snapshot().single()
        assertEquals(StepType.SWIPE, step.type)
        assertEquals(6, step.path.size)
        assertEquals(0.1f, step.path[0], 0.0001f)
        assertEquals(0.9f, step.path[4], 0.0001f)
        assertEquals(0.9f, step.y2, 0.0001f)
        assertEquals(300L, step.durationMs)
    }

    @Test
    fun moveStepMoveToqueESwipeInteiros() {
        val r = newRecorder()
        r.start()
        r.tap(250f, 500f, 40L, 1_000L, 1_040L)
        r.swipe(listOf(100f to 200f, 900f to 1800f), 200L, 1_200L, 1_400L)

        assertTrue(r.moveStep(0, 0.6f, 0.7f))
        val tap = r.snapshot()[0]
        assertEquals(0.6f, tap.x, 0.0001f)
        assertEquals(0.7f, tap.y, 0.0001f)

        assertTrue(r.moveStep(1, 0.2f, 0.3f)) // move o início em +0.1 / +0.1
        val swipe = r.snapshot()[1]
        assertEquals(0.2f, swipe.x, 0.0001f)
        assertEquals(0.3f, swipe.y, 0.0001f)
        assertEquals(1.0f, swipe.x2, 0.0001f) // 0.9 + 0.1 limitado a 1
        assertEquals(0.2f, swipe.path[0], 0.0001f) // 0.1 + 0.1 (x inicial)
        assertEquals(0.3f, swipe.path[1], 0.0001f) // 0.1 + 0.2 (y inicial)
        assertEquals(1.0f, swipe.path[2], 0.0001f) // 0.9 + 0.1 limitado a 1 (x final)
        assertEquals(1.0f, swipe.path[3], 0.0001f) // 0.9 + 0.2 limitado a 1 (y final)
        assertFalse(r.moveStep(99, 0.1f, 0.1f))
    }

    @Test
    fun desfazerRemoveUltimoPasso() {
        val r = newRecorder()
        r.start()
        r.tap(100f, 100f, 40L, 1_000L, 1_040L)
        r.tap(800f, 800f, 40L, 1_300L, 1_340L)
        assertEquals(2, r.count)
        assertTrue(r.undo())
        assertEquals(1, r.count)
        assertTrue(r.undo())
        assertFalse(r.undo())
    }

    @Test
    fun pausaNaoInflaAtrasoDoProximoPasso() {
        val r = newRecorder()
        r.start()
        r.tap(100f, 100f, 40L, 1_000L, 1_040L)
        now = 9_000L
        r.markBreak()
        r.tap(800f, 800f, 40L, 9_300L, 9_340L)
        assertEquals(300L, r.snapshot()[1].delayMs)
    }
}
