package org.trackedout.rewrite

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CommandRewriterTest {
    private val buyRule = RewriteRule("do2:cards/buy/adrenaline_rush", "do2-card buy adrenaline_rush", "cards.buy")
    private val playRule = RewriteRule("do2:cards/play/sneak", "do2-card play sneak", "cards.play")
    private val rewriter = CommandRewriter(listOf(buyRule, playRule))

    private fun rewritten(command: String): String =
        (rewriter.rewrite(command) as RewriteOutcome.Rewrite).newCommand

    @Test
    fun `plain function call`() {
        assertEquals("do2-card buy adrenaline_rush", rewritten("function do2:cards/buy/adrenaline_rush"))
    }

    @Test
    fun `leading slash is kept`() {
        assertEquals("/do2-card play sneak", rewritten("/function do2:cards/play/sneak"))
    }

    @Test
    fun `execute prefix is kept and only the function part is replaced`() {
        assertEquals(
            "execute as @p[tag=a] at @s run do2-card play sneak",
            rewritten("execute as @p[tag=a] at @s run function do2:cards/play/sneak"),
        )
    }

    @Test
    fun `nested execute replaces only the trailing function`() {
        assertEquals(
            "execute if entity @a run execute as @s run do2-card buy adrenaline_rush",
            rewritten("execute if entity @a run execute as @s run function do2:cards/buy/adrenaline_rush"),
        )
    }

    @Test
    fun `slash and execute together`() {
        assertEquals(
            "/execute as @a run do2-card play sneak",
            rewritten("/execute as @a run function do2:cards/play/sneak"),
        )
    }

    @Test
    fun `surrounding whitespace is ignored`() {
        assertEquals("do2-card play sneak", rewritten("  function   do2:cards/play/sneak \n"))
    }

    @Test
    fun `rule is reported with the outcome`() {
        val outcome = rewriter.rewrite("function do2:cards/play/sneak") as RewriteOutcome.Rewrite
        assertEquals(playRule, outcome.rule)
    }

    @Test
    fun `schedule function is skipped`() {
        val outcome = rewriter.rewrite("schedule function do2:cards/play/sneak 5t append")
        assertEquals(RewriteOutcome.Skipped(CommandRewriter.REASON_SCHEDULE, playRule), outcome)
    }

    @Test
    fun `schedule function inside execute is skipped`() {
        val outcome = rewriter.rewrite("execute as @a run schedule function do2:cards/play/sneak 1t")
        assertTrue(outcome is RewriteOutcome.Skipped)
    }

    @Test
    fun `execute store is skipped because the function result would change`() {
        val outcome = rewriter.rewrite("execute store result score @s x run function do2:cards/play/sneak")
        assertEquals(RewriteOutcome.Skipped(CommandRewriter.REASON_STORE, playRule), outcome)
    }

    @Test
    fun `non card functions are untouched`() {
        assertEquals(RewriteOutcome.NoMatch, rewriter.rewrite("function do2:audio/play/level01_door_open"))
        assertEquals(RewriteOutcome.NoMatch, rewriter.rewrite("execute as @a run function do2:events/start"))
    }

    @Test
    fun `non function commands are untouched`() {
        assertEquals(RewriteOutcome.NoMatch, rewriter.rewrite("setblock ~ ~ ~ minecraft:stone"))
        assertEquals(RewriteOutcome.NoMatch, rewriter.rewrite(""))
    }

    @Test
    fun `unknown card slug is reported as an unmatched card call`() {
        assertEquals(
            RewriteOutcome.UnmatchedCardCall(listOf("do2:cards/buy/not_a_card")),
            rewriter.rewrite("function do2:cards/buy/not_a_card"),
        )
    }

    @Test
    fun `card functions outside the rules are unmatched card calls`() {
        assertEquals(
            RewriteOutcome.UnmatchedCardCall(listOf("do2:cards/crown_shop_purchases/frozen_shard")),
            rewriter.rewrite("/function do2:cards/crown_shop_purchases/frozen_shard"),
        )
    }

    @Test
    fun `card function in an unsupported form is an unmatched card call`() {
        val outcome = rewriter.rewrite("execute if function do2:cards/play/sneak run say hi")
        assertTrue(outcome is RewriteOutcome.UnmatchedCardCall)
    }

    @Test
    fun `second run changes nothing`() {
        val commands = listOf(
            "function do2:cards/buy/adrenaline_rush",
            "/function do2:cards/play/sneak",
            "execute as @p run function do2:cards/play/sneak",
        )
        val firstPass = commands.map(::rewritten)

        firstPass.forEach { assertEquals(RewriteOutcome.NoMatch, rewriter.rewrite(it), "Rewrote again: $it") }
    }
}
