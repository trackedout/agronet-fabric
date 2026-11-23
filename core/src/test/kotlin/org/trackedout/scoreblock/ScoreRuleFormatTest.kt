package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.AllOf
import org.trackedout.scoreblock.rule.AnyOf
import org.trackedout.scoreblock.rule.Comparison
import org.trackedout.scoreblock.rule.GameFlag
import org.trackedout.scoreblock.rule.GameIs
import org.trackedout.scoreblock.rule.HasTag
import org.trackedout.scoreblock.rule.Not
import org.trackedout.scoreblock.rule.Once
import org.trackedout.scoreblock.rule.PlayerSelector
import org.trackedout.scoreblock.rule.RuleAdvancement
import org.trackedout.scoreblock.rule.RuleEvent
import org.trackedout.scoreblock.rule.ScoreEffect
import org.trackedout.scoreblock.rule.ScoreIs
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreSource
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.rule.SelectorSort
import org.trackedout.scoreblock.rule.Trigger

class ScoreRuleFormatTest {
    private val everything = ScoreRule(
        effects = listOf(
            ScoreEffect("hh.served"),
            ScoreEffect("hh.total", ScoreOperation.ADD_FROM, from = ScoreSource("hh.served"), target = ScoreTarget.HOLDER, holder = "\$game", track = false),
        ),
        condition = AllOf(listOf(HasTag("hh.cook"), Not(GameIs(GameFlag.ENDED)), AnyOf(listOf(ScoreIs("x", Comparison.GREATER_OR_EQUAL, 3))))),
        once = Once.PER_PLAYER,
        playerCooldownTicks = 40,
    )

    @Test
    fun `a rule with effects and conditions survives a round trip through json`() {
        assertEquals(everything, ScoreRule.fromJson(everything.toJson()))
    }

    @Test
    fun `a condition is written with its type, which is part of the world format`() {
        val json = ScoreRule("a", condition = ScoreIs("hh.level", Comparison.GREATER_OR_EQUAL, 3)).toJson()

        assertTrue(json.contains(""""if":{"type":"score","objective":"hh.level","op":">=","value":3}"""), json)
    }

    @Test
    fun `a rule from before the new fields reads and works as it did`() {
        val rule = ScoreRule.fromJson("""{"objective":"hh.served","operation":"add","amount":1,"target":"claim-owner","radius":16,"holder":"","cooldownTicks":0,"track":true}""")

        assertEquals(ScoreRule("hh.served"), rule)
    }

    @Test
    fun `a simple rule does not write the new fields`() {
        assertFalse(ScoreRule("hh.served").toJson().contains("effects"))
    }

    @Test
    fun `a condition of a type this Agronet does not know makes the rule unreadable`() {
        assertNull(ScoreRule.fromJson("""{"objective":"a","if":{"type":"from-the-future"}}"""))
    }

    @Test
    fun `a rule from a newer format does not work`() {
        val problem = ScoreRule("a", version = 2).problem()

        assertEquals("The rule is from a newer Agronet (rule version 2, this one reads up to 1)", problem)
    }

    @Test
    fun `a problem in one effect names the effect`() {
        val problem = ScoreRule(effects = listOf(ScoreEffect("ok"), ScoreEffect("bad name"))).problem()

        assertTrue(problem!!.startsWith("Effect 2: The objective"), problem)
    }

    @Test
    fun `copy and add-from need a from score`() {
        assertEquals("copy needs a from score", ScoreRule("a", ScoreOperation.COPY).problem())
        assertEquals("add-from needs a from score", ScoreRule(effects = listOf(ScoreEffect("a", ScoreOperation.ADD_FROM))).problem()?.removePrefix("Effect 1: "))
    }

    @Test
    fun `a holder target in an effect needs a holder name`() {
        val rule = ScoreRule(effects = listOf(ScoreEffect("a", target = ScoreTarget.HOLDER)))

        assertTrue(rule.problem()!!.contains("The holder"))
    }

    @Test
    fun `an all or any condition needs conditions`() {
        assertEquals("An all condition needs at least one condition", ScoreRule("a", condition = AllOf(emptyList())).problem())
        assertEquals("An any condition needs at least one condition", ScoreRule("a", condition = AnyOf(emptyList())).problem())
    }

    @Test
    fun `a condition names its objectives and holders correctly`() {
        assertTrue(ScoreRule("a", condition = ScoreIs("bad name", Comparison.EQUAL, 1)).problem()!!.startsWith("The objective"))
        assertTrue(ScoreRule("a", condition = ScoreIs("x", Comparison.EQUAL, 1, holder = "bad holder")).problem()!!.startsWith("The holder"))
    }

    @Test
    fun `conditions nested too deeply are refused`() {
        val deep = (1..10).fold<Int, org.trackedout.scoreblock.rule.Condition>(HasTag("t")) { inner, _ -> Not(inner) }

        assertEquals("The conditions are nested too deeply", ScoreRule("a", condition = deep).problem())
    }

    @Test
    fun `a negative player cooldown is refused`() {
        assertEquals("The player cooldown cannot be negative", ScoreRule("a", playerCooldownTicks = -1).problem())
    }

    @Test
    fun `the summary lists every effect and what limits the block`() {
        assertEquals(
            "Add 1 to hh.served for the claim owner; Add hh.served to hh.total for the holder \$game " +
                "only if (has the tag hh.cook and not the game has ended and (the player's x >= 3)) " +
                "(cooldown 0 ticks, 40 ticks per player, once per player, partly synced)",
            everything.summary(),
        )
    }

    @Test
    fun `a rule with only conditions and once still counts as advanced`() {
        assertTrue(ScoreRule("a", once = Once.PER_RUN).hasAdvancedFields())
        assertFalse(ScoreRule("a").hasAdvancedFields())
    }

    @Test
    fun `events, messages and advancements survive a round trip through json`() {
        val rule = ScoreRule(events = listOf(RuleEvent("hh-opened", 2, false, mapOf("a" to "b"))), messages = listOf("&aHi {player}"), advancements = listOf(RuleAdvancement("hh:start")))

        assertEquals(rule, ScoreRule.fromJson(rule.toJson()))
    }

    @Test
    fun `a block with outputs needs no objective`() {
        assertNull(ScoreRule(events = listOf(RuleEvent("hh-opened"))).problem())
        assertTrue(ScoreRule().problem()!!.startsWith("The objective"))
    }

    @Test
    fun `an event needs a plain name and a count`() {
        assertTrue(ScoreRule(events = listOf(RuleEvent("bad name"))).problem()!!.startsWith("The event"))
        assertEquals("The count of an event must be at least 1", ScoreRule(events = listOf(RuleEvent("e", count = 0))).problem())
    }

    @Test
    fun `an advancement needs a namespace`() {
        assertEquals("An advancement must be named like namespace:path, not 'start'", ScoreRule(advancements = listOf(RuleAdvancement("start"))).problem())
    }

    @Test
    fun `a message cannot be empty`() {
        assertTrue(ScoreRule("a", messages = listOf(" ")).problem()!!.startsWith("A message"))
    }

    @Test
    fun `targets, triggers and limits survive a round trip through json`() {
        val selector = PlayerSelector(tag = "cook", notTeam = "red", radius = 10, limit = 2, sort = SelectorSort.RANDOM)
        val rule = ScoreRule("a", target = ScoreTarget.SELECTOR, selector = selector, trigger = Trigger.WHILE_POWERED, minPulseTicks = 4, maxFires = 3, maxFiresPerPlayer = 1)

        assertEquals(rule, ScoreRule.fromJson(rule.toJson()))
    }

    @Test
    fun `the selector target needs a selector`() {
        assertEquals("The selector target needs a selector", ScoreRule("a", target = ScoreTarget.SELECTOR).problem())
    }

    @Test
    fun `a selector is checked`() {
        assertTrue(ScoreRule("a", target = ScoreTarget.SELECTOR, selector = PlayerSelector(radius = 0)).problem()!!.contains("radius"))
        assertTrue(ScoreRule("a", target = ScoreTarget.SELECTOR, selector = PlayerSelector(limit = 0)).problem()!!.contains("limit"))
        assertTrue(ScoreRule("a", target = ScoreTarget.SELECTOR, selector = PlayerSelector(tag = " ")).problem()!!.contains("tag"))
    }

    @Test
    fun `an extra holder must be a valid holder name`() {
        assertTrue(ScoreRule(effects = listOf(ScoreEffect("a", also = listOf("bad name")))).problem()!!.contains("The holder"))
    }

    @Test
    fun `the pulse and the fire limits cannot be negative`() {
        assertEquals("The minimum pulse cannot be negative", ScoreRule("a", minPulseTicks = -1).problem())
        assertEquals("The fire limits cannot be negative", ScoreRule("a", maxFires = -1).problem())
    }

    @Test
    fun `the readable json reads back as the same rule`() {
        assertEquals(everything, ScoreRule.fromJson(everything.toPrettyJson()))
    }
}
