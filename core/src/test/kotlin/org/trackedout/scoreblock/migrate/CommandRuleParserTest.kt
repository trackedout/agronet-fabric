package org.trackedout.scoreblock.migrate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.AllOf
import org.trackedout.scoreblock.rule.Comparison
import org.trackedout.scoreblock.rule.Not
import org.trackedout.scoreblock.rule.PlayerSelector
import org.trackedout.scoreblock.rule.RuleAdvancement
import org.trackedout.scoreblock.rule.RuleEvent
import org.trackedout.scoreblock.rule.ScoreComparedWithScore
import org.trackedout.scoreblock.rule.ScoreEffect
import org.trackedout.scoreblock.rule.ScoreIs
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreSource
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.rule.SelectorSort

class CommandRuleParserTest {
    private fun rule(command: String): ScoreRule = (CommandRuleParser.convert(command) as Conversion.Converted).rule

    private fun reason(command: String): String = (CommandRuleParser.convert(command) as Conversion.Unsupported).reason

    @Test
    fun `a converted rule does not track, so a migration stores nothing new`() {
        assertEquals(false, rule("scoreboard players add \$game hh.day 1").track)
    }

    @Test
    fun `adding to a fake player becomes a holder rule`() {
        val rule = rule("scoreboard players add \$game hh.day 2")

        assertEquals(ScoreRule("hh.day", ScoreOperation.ADD, 2, ScoreTarget.HOLDER, holder = "\$game", track = false), rule)
    }

    @Test
    fun `a leading slash and the remove and set subcommands are understood`() {
        assertEquals(ScoreOperation.REMOVE, rule("/scoreboard players remove \$game hh.day 1").operation)
        assertEquals(ScoreOperation.SET, rule("scoreboard players set \$game hh.day 5").operation)
    }

    @Test
    fun `the nearest player becomes the nearest-player target, within the distance asked for`() {
        val rule = rule("scoreboard players add @p[distance=..10] hh.served 1")

        assertEquals(listOf(ScoreTarget.NEAREST_PLAYER, 10), listOf(rule.target, rule.radius))
    }

    @Test
    fun `the nearest player without a distance is told to look 128 blocks around`() {
        val conversion = CommandRuleParser.convert("scoreboard players add @p hh.served 1") as Conversion.Converted

        assertTrue(conversion.notes.any { it.contains("no distance limit") })
    }

    @Test
    fun `all players with a tag and a team filter become a selector`() {
        val rule = rule("scoreboard players add @a[tag=cook,team=!red,distance=..5,limit=3,sort=furthest] hh.served 1")

        assertEquals(PlayerSelector(tag = "cook", notTeam = "red", radius = 5, limit = 3, sort = SelectorSort.FURTHEST), rule.selector)
    }

    @Test
    fun `a random player is a random selector with a limit of one`() {
        assertEquals(PlayerSelector(sort = SelectorSort.RANDOM, limit = 1), rule("scoreboard players add @r hh.x 1").selector)
    }

    @Test
    fun `reset becomes the reset operation`() {
        assertEquals(ScoreOperation.RESET, rule("scoreboard players reset \$game hh.day").operation)
    }

    @Test
    fun `operations become effects that read a score`() {
        val effect = rule("scoreboard players operation \$game hh.total += \$game hh.day").effects.single()

        assertEquals(ScoreEffect("hh.total", ScoreOperation.ADD_FROM, from = ScoreSource("hh.day", "\$game")), effect)
    }

    @Test
    fun `each operator maps to an operation and the unsupported ones are refused`() {
        assertEquals(ScoreOperation.COPY, rule("scoreboard players operation \$a x = \$b y").effects.single().operation)
        assertEquals(ScoreOperation.MULTIPLY, rule("scoreboard players operation \$a x *= \$b y").effects.single().operation)
        assertEquals(ScoreOperation.MODULO, rule("scoreboard players operation \$a x %= \$b y").effects.single().operation)
        assertEquals(ScoreOperation.REMOVE_FROM, rule("scoreboard players operation \$a x -= \$b y").effects.single().operation)
        assertTrue(reason("scoreboard players operation \$a x /= \$b y").contains("not supported"))
    }

    @Test
    fun `a score of the credited player is read from the player`() {
        val effect = rule("scoreboard players operation @p hh.total += @p hh.day").effects.single()

        assertNull(effect.from!!.holder)
    }

    @Test
    fun `a score of another player is refused`() {
        assertTrue(reason("scoreboard players operation @p hh.total += @a hh.day").contains("not the player the block credits"))
    }

    @Test
    fun `execute if score matches becomes a condition`() {
        val rule = rule("execute if score \$game hh.day matches 3.. run scoreboard players add @p hh.served 1")

        assertEquals(ScoreIs("hh.day", Comparison.GREATER_OR_EQUAL, 3, "\$game"), rule.condition)
    }

    @Test
    fun `unless negates and a range with both ends needs both`() {
        val rule = rule("execute unless score \$game hh.day matches 1..3 run scoreboard players add \$game hh.x 1")

        assertEquals(
            Not(AllOf(listOf(ScoreIs("hh.day", Comparison.GREATER_OR_EQUAL, 1, "\$game"), ScoreIs("hh.day", Comparison.LESS_OR_EQUAL, 3, "\$game")))),
            rule.condition,
        )
    }

    @Test
    fun `a condition on the credited player reads the player's score`() {
        val rule = rule("execute if score @p hh.level matches 5 run scoreboard players add @p hh.bonus 1")

        assertEquals(ScoreIs("hh.level", Comparison.EQUAL, 5, null), rule.condition)
    }

    @Test
    fun `several conditions are all required and two scores can be compared`() {
        val rule = rule("execute if score \$a x < \$b y if score \$a z matches ..4 run scoreboard players set \$a w 1")

        assertEquals(
            AllOf(
                listOf(
                    ScoreComparedWithScore("x", Comparison.LESS, ScoreSource("y", "\$b"), "\$a"),
                    ScoreIs("z", Comparison.LESS_OR_EQUAL, 4, "\$a"),
                ),
            ),
            rule.condition,
        )
    }

    @Test
    fun `log-event becomes an event for the block and says so`() {
        val conversion = CommandRuleParser.convert("log-event hh-opened 2") as Conversion.Converted

        assertEquals(listOf(RuleEvent("hh-opened", 2, perPlayer = false)), conversion.rule.events)
        assertTrue(conversion.notes.any { it.contains("for the block") })
    }

    @Test
    fun `tellraw with colors becomes a message with color codes`() {
        val rule = rule("""tellraw @a [{"text":"Served ","color":"green"},{"text":"a dish","bold":true}]""")

        assertEquals(listOf("&r&aServed &r&la dish"), rule.messages)
    }

    @Test
    fun `tellraw with a plain string keeps an ampersand safe`() {
        assertEquals(listOf("Fish && chips"), rule("""tellraw @a "Fish & chips"""").messages)
    }

    @Test
    fun `tellraw that needs a score or a translation is refused`() {
        assertTrue(reason("""tellraw @a {"score":{"name":"@p","objective":"x"}}""").contains("'score'"))
    }

    @Test
    fun `advancement grant only becomes an advancement`() {
        val rule = rule("advancement grant @p only hh:start served")

        assertEquals(listOf(RuleAdvancement("hh:start", "served")), rule.advancements)
    }

    @Test
    fun `commands that do something else are refused with the reason`() {
        assertTrue(reason("setblock 0 0 0 stone").contains("not a command a score block can do"))
        assertTrue(reason("execute as @a run scoreboard players add @s x 1").contains("execute as"))
        assertTrue(reason("scoreboard players add Ann hh.x 1").contains("not supported"))
        assertTrue(reason("scoreboard players add @s hh.x 1").contains("not supported"))
        assertTrue(reason("").contains("empty"))
    }

    @Test
    fun `a selector with filters that a score block does not have is refused`() {
        assertTrue(reason("scoreboard players add @a[scores={x=1}] hh.x 1").contains("not supported"))
        assertTrue(reason("scoreboard players add @a[distance=..500] hh.x 1").contains("not between"))
    }

    @Test
    fun `the tokenizer keeps brackets, braces and quotes together`() {
        assertEquals(
            listOf("tellraw", "@a[tag=a,team=b]", """{"text":"hello there"}"""),
            CommandRuleParser.tokenize("""tellraw @a[tag=a,team=b] {"text":"hello there"}"""),
        )
    }
}
