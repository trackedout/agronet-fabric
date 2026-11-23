package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.Trigger

class SignalTrackerTest {
    private val tracker = SignalTracker()
    private val fire = SignalAction(fire = true)

    private fun rule(trigger: Trigger = Trigger.RISING, minPulse: Int = 0) = ScoreRule("a", trigger = trigger, minPulseTicks = minPulse)

    @Test
    fun `a rising trigger fires when the signal turns on and not when it turns off`() {
        assertEquals(fire, tracker.onSignal(rule(), true, 0))
        assertEquals(SignalAction.NOTHING, tracker.onSignal(rule(), false, 5))
    }

    @Test
    fun `a falling trigger fires when the signal turns off`() {
        assertEquals(SignalAction.NOTHING, tracker.onSignal(rule(Trigger.FALLING), true, 0))
        assertEquals(fire, tracker.onSignal(rule(Trigger.FALLING), false, 5))
    }

    @Test
    fun `a trigger on both edges fires on each`() {
        assertEquals(fire, tracker.onSignal(rule(Trigger.BOTH), true, 0))
        assertEquals(fire, tracker.onSignal(rule(Trigger.BOTH), false, 5))
    }

    @Test
    fun `a minimum pulse makes the block check again after that many ticks`() {
        assertEquals(SignalAction(checkAfterTicks = 4), tracker.onSignal(rule(minPulse = 4), true, 10))
        assertEquals(fire, tracker.onCheck(rule(minPulse = 4), true, 14))
    }

    @Test
    fun `a signal that ends before the minimum pulse does not fire`() {
        tracker.onSignal(rule(minPulse = 4), true, 10)
        tracker.onSignal(rule(minPulse = 4), false, 12)

        assertEquals(SignalAction.NOTHING, tracker.onCheck(rule(minPulse = 4), false, 14))
    }

    @Test
    fun `a pulse fires once even when it is checked twice`() {
        tracker.onSignal(rule(minPulse = 2), true, 0)
        tracker.onCheck(rule(minPulse = 2), true, 2)

        assertEquals(SignalAction.NOTHING, tracker.onCheck(rule(minPulse = 2), true, 3))
    }

    @Test
    fun `a falling trigger ignores a pulse that was too short`() {
        tracker.onSignal(rule(Trigger.FALLING, 4), true, 0)

        assertEquals(SignalAction.NOTHING, tracker.onSignal(rule(Trigger.FALLING, 4), false, 2))
    }

    @Test
    fun `a trigger while powered fires now and every tick after`() {
        assertEquals(SignalAction(fire = true, checkAfterTicks = 1), tracker.onSignal(rule(Trigger.WHILE_POWERED), true, 0))
        assertEquals(SignalAction(fire = true, checkAfterTicks = 1), tracker.onCheck(rule(Trigger.WHILE_POWERED), true, 1))
    }

    @Test
    fun `a trigger while powered stops when the signal ends`() {
        tracker.onSignal(rule(Trigger.WHILE_POWERED), true, 0)

        assertEquals(SignalAction.NOTHING, tracker.onCheck(rule(Trigger.WHILE_POWERED), false, 1))
    }

    @Test
    fun `a trigger while powered waits for the minimum pulse before it starts`() {
        assertEquals(SignalAction(checkAfterTicks = 3), tracker.onSignal(rule(Trigger.WHILE_POWERED, 3), true, 0))
        assertEquals(SignalAction(fire = true, checkAfterTicks = 1), tracker.onCheck(rule(Trigger.WHILE_POWERED, 3), true, 3))
    }

    @Test
    fun `a block loaded with its signal on starts counting at its first check`() {
        assertEquals(SignalAction(checkAfterTicks = 2), tracker.onCheck(rule(minPulse = 2), true, 100))
    }
}
