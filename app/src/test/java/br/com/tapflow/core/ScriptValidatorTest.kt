package br.com.tapflow.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScriptValidatorTest {

    private fun script(name: String, vararg steps: Step) = Script(
        name = name,
        steps = steps.toMutableList()
    )

    private fun tap(delayMs: Long = 100) = Step(type = StepType.TAP, delayMs = delayMs)

    private fun resolver(vararg scripts: Script): (String) -> Script? {
        val map = scripts.associateBy { it.id }
        return { map[it] }
    }

    @Test
    fun scriptVazioEhRejeitado() {
        val s = script("vazio")
        assertEquals("Script sem passos", ScriptValidator.validate(s) { null })
    }

    @Test
    fun loopBalanceadoEhValido() {
        val s = script(
            "ok",
            tap(),
            Step(type = StepType.LOOP_START, repeat = 3),
            tap(),
            tap(),
            Step(type = StepType.LOOP_END),
            tap()
        )
        assertNull(ScriptValidator.validate(s) { null })
    }

    @Test
    fun loopAninhadoEhValido() {
        val s = script(
            "aninhado",
            Step(type = StepType.LOOP_START, repeat = 2),
            tap(),
            Step(type = StepType.LOOP_START, repeat = 4),
            tap(),
            Step(type = StepType.LOOP_END),
            Step(type = StepType.LOOP_END)
        )
        assertNull(ScriptValidator.validate(s) { null })
    }

    @Test
    fun loopSemFimEhRejeitado() {
        val s = script("semFim", Step(type = StepType.LOOP_START, repeat = 2), tap())
        assertNotNull(ScriptValidator.validate(s) { null })
    }

    @Test
    fun fimSemInicioEhRejeitado() {
        val s = script("semInicio", tap(), Step(type = StepType.LOOP_END))
        assertNotNull(ScriptValidator.validate(s) { null })
    }

    @Test
    fun loopComZeroRepeticoesEhRejeitado() {
        val s = script(
            "zero",
            Step(type = StepType.LOOP_START, repeat = 0),
            tap(),
            Step(type = StepType.LOOP_END)
        )
        assertNotNull(ScriptValidator.validate(s) { null })
    }

    @Test
    fun subscriptAusenteEhRejeitado() {
        val s = script("chama", Step(type = StepType.RUN_SCRIPT, scriptId = "naoExiste", repeat = 1))
        assertNotNull(ScriptValidator.validate(s) { null })
    }

    @Test
    fun subscriptValidoEhAceito() {
        val sub = script("sub", tap())
        val s = script("principal", tap(), Step(type = StepType.RUN_SCRIPT, scriptId = sub.id, repeat = 2), tap())
        assertNull(ScriptValidator.validate(s, resolver(sub)))
    }

    @Test
    fun cicloDeScriptsEhRejeitado() {
        val a = script("A", Step(type = StepType.RUN_SCRIPT, scriptId = "b-id", repeat = 1))
        a.id = "a-id"
        val b = script("B", Step(type = StepType.RUN_SCRIPT, scriptId = "a-id", repeat = 1))
        b.id = "b-id"
        assertNotNull(ScriptValidator.validate(a, resolver(a, b)))
    }

    @Test
    fun loopSemFimDentroDeSubscriptEhRejeitado() {
        val sub = script("sub", Step(type = StepType.LOOP_START, repeat = 2), tap())
        val s = script("principal", Step(type = StepType.RUN_SCRIPT, scriptId = sub.id, repeat = 1))
        assertNotNull(ScriptValidator.validate(s, resolver(sub)))
    }

    @Test
    fun totalMsDeLoopConsideraApenasAtraso() {
        assertEquals(50L, Step(type = StepType.LOOP_START, delayMs = 50).totalMs())
        assertEquals(20L, Step(type = StepType.LOOP_END, delayMs = 20).totalMs())
        assertEquals(350L, Step(type = StepType.TAP, delayMs = 300, holdMs = 50).totalMs())
    }
}
