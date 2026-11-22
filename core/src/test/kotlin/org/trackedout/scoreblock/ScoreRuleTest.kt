package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ScoreRuleTest {
    @Test
    fun `a rule defaults to adding one to the claim owner and tracking it`() {
        val rule = ScoreRule(objective = "hh.served")

        assertEquals(ScoreOperation.ADD, rule.operation)
        assertEquals(1, rule.amount)
        assertEquals(ScoreTarget.CLAIM_OWNER, rule.target)
        assertEquals(true, rule.track)
        assertNull(rule.problem())
    }

    @Test
    fun `a rule survives a round trip through json`() {
        val rule = ScoreRule("hh.day", ScoreOperation.SET, 3, ScoreTarget.HOLDER, holder = "\$game", cooldownTicks = 20, track = false)

        assertEquals(rule, ScoreRule.fromJson(rule.toJson()))
    }

    @Test
    fun `json names are stable because they are stored in the world`() {
        assertEquals(
            """{"objective":"hh.served","operation":"add","amount":1,"target":"claim-owner","radius":16,"holder":"","cooldownTicks":0,"track":true}""",
            ScoreRule("hh.served").toJson(),
        )
    }

    @Test
    fun `json that is not a rule reads as none`() {
        assertNull(ScoreRule.fromJson(""))
        assertNull(ScoreRule.fromJson("{}"))
        assertNull(ScoreRule.fromJson("not json"))
    }

    @Test
    fun `an unknown field is ignored so that a newer world can be read`() {
        assertEquals(ScoreRule("hh.served"), ScoreRule.fromJson("""{"objective":"hh.served","future":1}"""))
    }

    @Test
    fun `an objective needs a plain name`() {
        assertEquals(true, ScoreRule(objective = "").problem()?.startsWith("The objective"))
        assertEquals(true, ScoreRule(objective = "has space").problem()?.startsWith("The objective"))
        assertEquals(true, ScoreRule(objective = "a".repeat(65)).problem()?.startsWith("The objective"))
        assertNull(ScoreRule(objective = "hh.food-served_1+").problem())
    }

    @Test
    fun `the radius is bounded`() {
        assertEquals(true, ScoreRule("a", radius = 0).problem()?.startsWith("The radius"))
        assertEquals(true, ScoreRule("a", radius = 129).problem()?.startsWith("The radius"))
        assertNull(ScoreRule("a", radius = 128).problem())
    }

    @Test
    fun `a holder target needs a holder name`() {
        assertEquals(true, ScoreRule("a", target = ScoreTarget.HOLDER).problem()?.startsWith("The holder"))
        assertNull(ScoreRule("a", target = ScoreTarget.HOLDER, holder = "\$game").problem())
    }

    @Test
    fun `a negative cooldown is refused`() {
        assertEquals("The cooldown cannot be negative", ScoreRule("a", cooldownTicks = -1).problem())
    }
}
