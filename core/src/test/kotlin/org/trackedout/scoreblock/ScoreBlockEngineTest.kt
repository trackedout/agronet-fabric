package org.trackedout.scoreblock

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget
import org.junit.jupiter.api.io.TempDir
import org.trackedout.RunContext
import org.trackedout.client.models.Score
import org.trackedout.run.ScorePublisher
import org.trackedout.run.ScoreboardAccess
import java.nio.file.Path

class ScoreBlockEngineTest {
    @TempDir
    lateinit var directory: Path

    private class FakeScoreboard : ScoreboardAccess {
        val objectives = mutableSetOf<String>()
        val scores = mutableMapOf<Pair<String, String>, Int>()
        override fun hasObjective(name: String) = name in objectives
        override fun scoreOf(holder: String, objective: String) = scores[holder to objective]
        override fun setScore(holder: String, objective: String, value: Int) {
            scores[holder to objective] = value
        }

        override fun createObjective(name: String) {
            objectives += name
        }
    }

    private val scoreboard = FakeScoreboard()
    private val stored = mutableListOf<Score>()
    private lateinit var tracked: TrackedObjectives
    private lateinit var engine: ScoreBlockEngine

    @BeforeEach
    fun setUp() {
        tracked = TrackedObjectives(directory.resolve("tracked.json"))
        engine = ScoreBlockEngine(scoreboard, ScorePublisher { stored += it }, tracked) { it() }
        RunContext.initialized = true
        RunContext.runLeague = "hungry-hermits"
        RunContext.claimOwner = "Ann"
        RunContext.runPlayers = setOf("Ann", "Bob")
    }

    @AfterEach
    fun reset() {
        RunContext.initialized = false
        RunContext.runLeague = null
        RunContext.claimOwner = null
        RunContext.runPlayers = emptySet()
    }

    private fun fire(rule: ScoreRule, nearby: List<String> = emptyList()) = engine.fire(rule) { nearby }

    @Test
    fun `the claim owner is credited by default and the objective is created`() {
        val credited = fire(ScoreRule("hh.served"))

        assertEquals(listOf("Ann"), credited.holders)
        assertTrue(scoreboard.hasObjective("hh.served"))
        assertEquals(1, scoreboard.scoreOf("Ann", "hh.served"))
    }

    @Test
    fun `add and remove change the current score and set replaces it`() {
        fire(ScoreRule("hh.served", ScoreOperation.ADD, 5))
        fire(ScoreRule("hh.served", ScoreOperation.REMOVE, 2))
        assertEquals(3, scoreboard.scoreOf("Ann", "hh.served"))

        fire(ScoreRule("hh.served", ScoreOperation.SET, 10))
        assertEquals(10, scoreboard.scoreOf("Ann", "hh.served"))
    }

    @Test
    fun `every run player is credited when asked to`() {
        fire(ScoreRule("hh.served", target = ScoreTarget.RUN_PLAYERS))

        assertEquals(1, scoreboard.scoreOf("Ann", "hh.served"))
        assertEquals(1, scoreboard.scoreOf("Bob", "hh.served"))
    }

    @Test
    fun `players near the block are credited and nobody else`() {
        fire(ScoreRule("hh.served", target = ScoreTarget.NEARBY_PLAYERS), nearby = listOf("Cy"))

        assertEquals(1, scoreboard.scoreOf("Cy", "hh.served"))
        assertEquals(null, scoreboard.scoreOf("Ann", "hh.served"))
    }

    @Test
    fun `the nearby players are only looked up when the rule needs them`() {
        var looked = false

        engine.fire(ScoreRule("hh.served")) { looked = true; emptyList() }

        assertFalse(looked)
    }

    @Test
    fun `a named holder gets the score`() {
        fire(ScoreRule("hh.day", ScoreOperation.SET, 2, ScoreTarget.HOLDER, holder = "\$game"))

        assertEquals(2, scoreboard.scoreOf("\$game", "hh.day"))
    }

    @Test
    fun `a tracked score is stored under the run's league as it changes`() {
        fire(ScoreRule("hh.served", ScoreOperation.ADD, 2))
        fire(ScoreRule("hh.served", ScoreOperation.ADD, 2))

        assertEquals(listOf(2, 4), stored.map { it.value!!.toInt() })
        assertEquals("Ann", stored.first().player)
        assertEquals("hungry-hermits", stored.first().slug)
        assertEquals("hh.served", stored.first().key)
        assertEquals(setOf("hh.served"), tracked.all())
    }

    @Test
    fun `an untracked score stays on the scoreboard`() {
        fire(ScoreRule("hh.local", track = false))

        assertEquals(1, scoreboard.scoreOf("Ann", "hh.local"))
        assertEquals(emptyList<Score>(), stored)
        assertEquals(emptySet<String>(), tracked.all())
    }

    @Test
    fun `nothing is stored without a run`() {
        RunContext.initialized = false
        RunContext.claimOwner = null

        fire(ScoreRule("hh.served", target = ScoreTarget.HOLDER, holder = "\$game"))

        assertEquals(1, scoreboard.scoreOf("\$game", "hh.served"))
        assertEquals(emptyList<Score>(), stored)
    }

    @Test
    fun `a rule with nobody to credit changes nothing`() {
        RunContext.claimOwner = null

        val credited = fire(ScoreRule("hh.served"))

        assertEquals(emptyList<String>(), credited.holders)
        assertFalse(scoreboard.hasObjective("hh.served"))
    }

    @Test
    fun `an invalid rule changes nothing`() {
        val credited = fire(ScoreRule("bad name"))

        assertEquals(emptyList<String>(), credited.holders)
        assertEquals(emptyMap<Pair<String, String>, Int>(), scoreboard.scores)
    }

    @Test
    fun `leaving stores the tracked scores the player has`() {
        fire(ScoreRule("hh.served", ScoreOperation.ADD, 3))
        fire(ScoreRule("hh.tips", ScoreOperation.ADD, 7))
        stored.clear()

        TrackedScoreSync(scoreboard, ScorePublisher { stored += it }, tracked) { it() }.sync("Ann")

        assertEquals(mapOf("hh.served" to 3, "hh.tips" to 7), stored.associate { it.key!! to it.value!!.toInt() })
    }

    @Test
    fun `leaving stores nothing for a player without tracked scores`() {
        fire(ScoreRule("hh.served"))
        stored.clear()

        TrackedScoreSync(scoreboard, ScorePublisher { stored += it }, tracked) { it() }.sync("Zed")

        assertEquals(emptyList<Score>(), stored)
    }
}
