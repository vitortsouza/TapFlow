package br.com.tapflow.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepMoverTest {

    @Test
    fun moveTapChangesOnlyAnchorAndClamps() {
        val s = Step(type = StepType.TAP, x = 0.2f, y = 0.3f)
        assertTrue(StepMover.moveAnchor(s, 0.9f, 0.1f))
        assertEquals(0.9f, s.x, 0.0001f)
        assertEquals(0.1f, s.y, 0.0001f)
        assertTrue(StepMover.moveAnchor(s, 2f, -1f))
        assertEquals(1f, s.x, 0.0001f)
        assertEquals(0f, s.y, 0.0001f)
    }

    @Test
    fun moveSwipeShiftsPathAndEndPointWithoutResizing() {
        val s = Step(
            type = StepType.SWIPE,
            x = 0.2f, y = 0.2f, x2 = 0.4f, y2 = 0.4f,
            path = mutableListOf(0.2f, 0.2f, 0.3f, 0.3f, 0.4f, 0.4f),
            path2 = mutableListOf(0.2f, 0.2f, 0.4f, 0.4f)
        )
        assertTrue(StepMover.moveAnchor(s, 0.5f, 0.2f))
        assertEquals(0.5f, s.x, 0.0001f)
        assertEquals(0.2f, s.y, 0.0001f)
        assertEquals(0.7f, s.x2, 0.0001f)
        assertEquals(0.4f, s.y2, 0.0001f)
        assertEquals(0.5f, s.path[0], 0.0001f)
        assertEquals(0.6f, s.path[2], 0.0001f)
        assertEquals(0.7f, s.path[4], 0.0001f)
        assertEquals(0.7f, s.path2[2], 0.0001f)
    }

    @Test
    fun waitAndRunScriptAreNotMovable() {
        val wait = Step(type = StepType.WAIT, x = 0.1f, y = 0.1f)
        val run = Step(type = StepType.RUN_SCRIPT, x = 0.1f, y = 0.1f)
        assertFalse(StepMover.isMovable(wait))
        assertFalse(StepMover.isMovable(run))
        assertFalse(StepMover.moveAnchor(wait, 0.5f, 0.5f))
        assertEquals(0.1f, wait.x, 0.0001f)
    }
}
