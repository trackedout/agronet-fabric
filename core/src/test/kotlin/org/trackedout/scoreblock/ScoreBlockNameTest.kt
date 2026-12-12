package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.ScoreRule

class ScoreBlockNameTest {
    @Test
    fun `a block without a name is listed by its first objective`() {
        assertEquals("a", ScoreRule("a").withObjectives(listOf("a", "b")).displayName())
    }

    @Test
    fun `a name replaces the first objective in the list`() {
        assertEquals("Day counter", ScoreRule("a", name = "Day counter").displayName())
    }

    @Test
    fun `a blank name counts as no name`() {
        assertEquals("a", ScoreRule("a", name = "  ").displayName())
    }

    @Test
    fun `a rule without objectives has an empty default name`() {
        assertEquals("", ScoreRule(objective = "").displayName())
    }

    @Test
    fun `the name is kept when the objectives change`() {
        assertEquals("Day counter", ScoreRule("a", name = "Day counter").withObjectives(listOf("x", "y")).name)
    }

    @Test
    fun `a name survives a round trip through json and an empty one is not written`() {
        val named = ScoreRule("a", name = "Day counter")

        assertEquals(named, ScoreRule.fromJson(named.toJson()))
        assertEquals(false, ScoreRule("a").toJson().contains("name"))
    }

    @Test
    fun `a name that is too long is refused`() {
        assertNull(ScoreRule("a", name = "n".repeat(64)).problem())
        assertEquals("The name must have at most 64 characters", ScoreRule("a", name = "n".repeat(65)).problem())
    }
}
