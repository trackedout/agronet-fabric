package org.trackedout.run

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class InitRunWithScoresTest {
    private class FakeScoreboard(private val objectives: Set<String>) : ScoreboardAccess {
        val scores = mutableMapOf<Pair<String, String>, Int>()

        override fun hasObjective(name: String) = name in objectives
        override fun scoreOf(holder: String, objective: String) = scores[holder to objective]
        override fun setScore(holder: String, objective: String, value: Int) { scores[holder to objective] = value }
        override fun createObjective(name: String) = Unit
    }

    @Test
    fun `sets the score of each holder and objective`() {
        val scoreboard = FakeScoreboard(setOf("do2.config.ec.level1Zones", "do2.config.ec.level2Zones"))

        applyInitRunWithScores(mapOf("\$dungeon" to mapOf("do2.config.ec.level1Zones" to 0, "do2.config.ec.level2Zones" to 0)), scoreboard)

        assertEquals(0, scoreboard.scoreOf("\$dungeon", "do2.config.ec.level2Zones"))
    }

    @Test
    fun `replaces a score the server already has`() {
        val scoreboard = FakeScoreboard(setOf("do2.config.ec.level1Zones")).apply { setScore("\$dungeon", "do2.config.ec.level1Zones", 1) }

        applyInitRunWithScores(mapOf("\$dungeon" to mapOf("do2.config.ec.level1Zones" to 0)), scoreboard)

        assertEquals(0, scoreboard.scoreOf("\$dungeon", "do2.config.ec.level1Zones"))
    }

    @Test
    fun `skips an objective the server does not have`() {
        val scoreboard = FakeScoreboard(emptySet())

        applyInitRunWithScores(mapOf("\$dungeon" to mapOf("do2.config.ec.level1Zones" to 0)), scoreboard)

        assertNull(scoreboard.scoreOf("\$dungeon", "do2.config.ec.level1Zones"))
    }

    @Test
    fun `does nothing for a league without scores`() {
        val scoreboard = FakeScoreboard(setOf("do2.config.ec.level1Zones"))

        applyInitRunWithScores(null, scoreboard)

        assertEquals(emptyMap<Pair<String, String>, Int>(), scoreboard.scores)
    }
}
