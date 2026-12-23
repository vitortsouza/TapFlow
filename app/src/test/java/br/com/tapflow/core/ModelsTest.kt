package br.com.tapflow.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {

    @Test
    fun scriptV3ComLoopFazRoundTrip() {
        val s = Script(name = "loop")
        s.steps.add(Step(type = StepType.TAP, x = 0.25f, y = 0.75f, delayMs = 120))
        s.steps.add(Step(type = StepType.LOOP_START, repeat = 5, delayMs = 10))
        s.steps.add(Step(type = StepType.SWIPE, x = 0.1f, y = 0.2f, x2 = 0.8f, y2 = 0.9f,
            path = mutableListOf(0.1f, 0.2f, 0.5f, 0.5f, 0.8f, 0.9f)))
        s.steps.add(Step(type = StepType.RUN_SCRIPT, scriptId = "sub-1", repeat = 3))
        s.steps.add(Step(type = StepType.LOOP_END))
        s.steps.add(Step(type = StepType.WAIT, delayMs = 2000))

        val json = JSONObject(s.toJson().toString())
        assertEquals(3, json.getInt("version"))
        val back = Script.fromJson(json)
        assertEquals(s.steps.size, back.steps.size)
        assertEquals(StepType.LOOP_START, back.steps[1].type)
        assertEquals(5, back.steps[1].repeat)
        assertEquals(StepType.SWIPE, back.steps[2].type)
        assertEquals(6, back.steps[2].path.size)
        assertEquals(0.5f, back.steps[2].path[2], 0.0001f)
        assertEquals(StepType.RUN_SCRIPT, back.steps[3].type)
        assertEquals("sub-1", back.steps[3].scriptId)
        assertEquals(3, back.steps[3].repeat)
        assertEquals(StepType.LOOP_END, back.steps[4].type)
        assertEquals(StepType.WAIT, back.steps[5].type)
        assertEquals(2000L, back.steps[5].delayMs)
    }

    @Test
    fun scriptAntigoVersao1ComRepeatZeroViraUmaVez() {
        val json = JSONObject()
            .put("version", 1)
            .put("id", "abc")
            .put("name", "antigo")
            .put("repeat", 0)
            .put("steps", org.json.JSONArray().put(JSONObject().put("type", "TAP")))
        val s = Script.fromJson(json)
        assertEquals(1, s.repeat)
        assertEquals(1, s.steps.size)
    }

    @Test
    fun tipoDesconhecidoCaiParaTap() {
        val step = Step.fromJson(JSONObject().put("type", "TYPE_FUTURO"))
        assertEquals(StepType.TAP, step.type)
    }

    @Test
    fun repeatMenorQueUmEhLimitado() {
        val step = Step.fromJson(JSONObject().put("type", "RUN_SCRIPT").put("repeat", 0))
        assertEquals(1, step.repeat)
        val fingers = Step.fromJson(JSONObject().put("type", "SWIPE").put("fingers", 9))
        assertEquals(2, fingers.fingers)
    }

    @Test
    fun esperaInteligenteFazRoundTrip() {
        val s = Step(type = StepType.TAP, x = 0.3f, y = 0.4f,
            waitKind = "viewId", waitText = "com.app:id/botao", waitTimeoutMs = 4500L)
        val json = JSONObject(s.toJson().toString())
        val back = Step.fromJson(json)
        assertEquals("viewId", back.waitKind)
        assertEquals("com.app:id/botao", back.waitText)
        assertEquals(4500L, back.waitTimeoutMs)
        val off = Step.fromJson(JSONObject(Step().toJson().toString()))
        assertEquals("", off.waitText)
        assertEquals(0L, off.waitTimeoutMs)
    }

    @Test
    fun defaultsDoModelo() {
        val s = Script()
        assertEquals(1, s.repeat)
        assertFalse(s.autoRun)
        assertEquals(0.5f, Step().x, 0.0001f)
        assertEquals(0.5f, Step().y, 0.0001f)
        assertTrue(Step().path.isEmpty())
        assertEquals(59L, Step(type = StepType.TAP, delayMs = 40, holdMs = 19).totalMs())
    }
}
