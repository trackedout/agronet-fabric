package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.ScoreEffect
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget

class SharedObjectivesTest {
    private val plain = ScoreRule("hh.run.points", ScoreOperation.SET, 0, ScoreTarget.RUN_PLAYERS, track = false)

    @Test
    fun `several objectives become one effect each with the operation and amount of the rule`() {
        val rule = plain.withObjectives(listOf("a", "b"))

        assertEquals(listOf("a", "b"), rule.resolvedEffects().map { it.objective })
        assertEquals(listOf(ScoreOperation.SET, ScoreOperation.SET), rule.resolvedEffects().map { it.operation })
        assertEquals(listOf(ScoreTarget.RUN_PLAYERS, ScoreTarget.RUN_PLAYERS), rule.resolvedEffects().map { it.target })
    }

    @Test
    fun `one objective is stored without effects`() {
        assertEquals(plain.copy(objective = "a"), plain.withObjectives(listOf("a", "b")).withObjectives(listOf("a")))
    }

    @Test
    fun `the form reads back the objectives it wrote`() {
        val shared = plain.withObjectives(listOf("a", "b")).sharedObjectives()

        assertEquals(listOf("a", "b"), shared?.objectives)
        assertEquals(plain.copy(objective = "a"), shared?.rule)
    }

    @Test
    fun `effects that differ in more than the objective are left to json`() {
        val rule = ScoreRule(effects = listOf(ScoreEffect("a"), ScoreEffect("b", ScoreOperation.REMOVE)))

        assertNull(rule.sharedObjectives())
        assertEquals(true, rule.hasAdvancedFields())
    }

    @Test
    fun `effects that only differ in the objective are not advanced`() {
        assertEquals(false, plain.withObjectives(listOf("a", "b")).hasAdvancedFields())
    }

    @Test
    fun `an effect with its own target is folded into the rule`() {
        val rule = ScoreRule(effects = listOf(ScoreEffect("a", target = ScoreTarget.RUN_PLAYERS), ScoreEffect("b", target = ScoreTarget.RUN_PLAYERS)))

        assertEquals(ScoreTarget.RUN_PLAYERS, rule.sharedObjectives()?.rule?.target)
    }

    @Test
    fun `a rule with no objective has an empty list`() {
        assertEquals(emptyList<String>(), ScoreRule(objective = "").sharedObjectives()?.objectives)
    }
}
