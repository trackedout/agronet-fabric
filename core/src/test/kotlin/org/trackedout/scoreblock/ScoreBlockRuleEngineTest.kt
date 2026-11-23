package org.trackedout.scoreblock

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.trackedout.RunContext
import org.trackedout.client.models.Event
import org.trackedout.client.models.Score
import org.trackedout.run.ScorePublisher
import org.trackedout.run.ScoreboardAccess
import org.trackedout.scoreblock.rule.AllOf
import org.trackedout.scoreblock.rule.AlreadyFired
import org.trackedout.scoreblock.rule.AnyOf
import org.trackedout.scoreblock.rule.Comparison
import org.trackedout.scoreblock.rule.FiredScope
import org.trackedout.scoreblock.rule.GameFlag
import org.trackedout.scoreblock.rule.GameIs
import org.trackedout.scoreblock.rule.HasTag
import org.trackedout.scoreblock.rule.Not
import org.trackedout.scoreblock.rule.Once
import org.trackedout.scoreblock.rule.PlayerSelector
import org.trackedout.scoreblock.rule.RuleAdvancement
import org.trackedout.scoreblock.rule.RuleEvent
import org.trackedout.scoreblock.rule.OnTeam
import org.trackedout.scoreblock.rule.RunIs
import org.trackedout.scoreblock.rule.ScoreComparedWithScore
import org.trackedout.scoreblock.rule.ScoreEffect
import org.trackedout.scoreblock.rule.ScoreIs
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreSource
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.rule.SelectorSort
import java.nio.file.Path

class ScoreBlockRuleEngineTest {
    @TempDir
    lateinit var directory: Path

    private class FakeScoreboard : ScoreboardAccess {
        val scores = mutableMapOf<Pair<String, String>, Int>()
        override fun hasObjective(name: String) = true
        override fun scoreOf(holder: String, objective: String) = scores[holder to objective]
        override fun setScore(holder: String, objective: String, value: Int) {
            scores[holder to objective] = value
        }

        override fun resetScore(holder: String, objective: String) {
            scores.remove(holder to objective)
        }

        override fun createObjective(name: String) = Unit
    }

    private class FakePlayers : PlayerFacts {
        val tags = mutableSetOf<Pair<String, String>>()
        val teams = mutableSetOf<Pair<String, String>>()
        override fun hasTag(player: String, tag: String) = (player to tag) in tags
        override fun isOnTeam(player: String, team: String) = (player to team) in teams
    }

    private class FakeOutputs : RuleOutputs {
        val told = mutableListOf<Pair<String, String>>()
        val granted = mutableListOf<Triple<String, String, String?>>()
        val events = mutableListOf<Event>()
        override fun tell(player: String, message: String) {
            told += player to message
        }

        override fun grantAdvancement(player: String, advancement: String, criterion: String?) {
            granted += Triple(player, advancement, criterion)
        }

        override fun storeEvent(event: Event) {
            events += event
        }
    }

    private val outputs = FakeOutputs()
    private val scoreboard = FakeScoreboard()
    private val players = FakePlayers()
    private val stored = mutableListOf<Score>()
    private val originalRunId = RunContext.runId
    private lateinit var engine: ScoreBlockEngine

    @BeforeEach
    fun setUp() {
        engine = ScoreBlockEngine(
            scoreboard, ScorePublisher { stored += it }, TrackedObjectives(directory.resolve("tracked.json")), players,
            RunLedger(), outputs, async = { it() },
        )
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
        RunContext.gameStarted = false
        RunContext.runId = originalRunId
    }

    private fun fire(rule: ScoreRule, tick: Long = 0, mode: FireMode = FireMode.NORMAL, nearby: List<String> = emptyList()) =
        engine.fire(rule, FireRequest("block-1", tick, mode)) { nearby }

    private fun score(holder: String, objective: String) = scoreboard.scores[holder to objective]

    private fun ruleWith(vararg effects: ScoreEffect, condition: org.trackedout.scoreblock.rule.Condition? = null, once: Once = Once.NEVER) =
        ScoreRule(effects = effects.toList(), condition = condition, once = once)

    @Test
    fun `a condition on a score lets the block change the score when it holds`() {
        scoreboard.scores["Ann" to "hh.level"] = 3

        fire(ScoreRule("hh.bonus", condition = ScoreIs("hh.level", Comparison.GREATER_OR_EQUAL, 3)))

        assertEquals(1, score("Ann", "hh.bonus"))
    }

    @Test
    fun `a condition that does not hold changes nothing and says why`() {
        scoreboard.scores["Ann" to "hh.level"] = 2

        val result = fire(ScoreRule("hh.bonus", condition = ScoreIs("hh.level", Comparison.GREATER_OR_EQUAL, 3)))

        assertEquals("hh.level of Ann is 2, it must be >= 3", result.ignoredBecause)
        assertNull(score("Ann", "hh.bonus"))
    }

    @Test
    fun `a score that is not set counts as 0`() {
        fire(ScoreRule("hh.bonus", condition = ScoreIs("hh.level", Comparison.EQUAL, 0)))

        assertEquals(1, score("Ann", "hh.bonus"))
    }

    @Test
    fun `a condition can read the score of a named holder`() {
        scoreboard.scores["\$dungeon" to "hh.floor"] = 4

        fire(ScoreRule("hh.bonus", condition = ScoreIs("hh.floor", Comparison.GREATER, 3, holder = "\$dungeon")))

        assertEquals(1, score("Ann", "hh.bonus"))
    }

    @Test
    fun `a condition can compare two scores`() {
        scoreboard.scores["Ann" to "hh.served"] = 5
        scoreboard.scores["\$dungeon" to "hh.orders"] = 5

        fire(ScoreRule("hh.done", condition = ScoreComparedWithScore("hh.served", Comparison.EQUAL, ScoreSource("hh.orders", "\$dungeon"))))

        assertEquals(1, score("Ann", "hh.done"))
    }

    @Test
    fun `a condition on a tag credits only the players who have it`() {
        players.tags += "Bob" to "hh.cook"

        fire(ScoreRule("hh.cooked", target = ScoreTarget.RUN_PLAYERS, condition = HasTag("hh.cook")))

        assertEquals(mapOf(("Bob" to "hh.cooked") to 1), scoreboard.scores)
    }

    @Test
    fun `a condition on a team credits only the players on it`() {
        players.teams += "Ann" to "red"

        fire(ScoreRule("hh.points", target = ScoreTarget.RUN_PLAYERS, condition = OnTeam("red")))

        assertEquals(mapOf(("Ann" to "hh.points") to 1), scoreboard.scores)
    }

    @Test
    fun `a condition on the game state needs the game to be in it`() {
        val rule = ScoreRule("hh.bonus", condition = GameIs(GameFlag.STARTED))

        assertEquals("the game has not started", fire(rule).ignoredBecause)
        RunContext.gameStarted = true
        assertEquals(listOf("Ann"), fire(rule).holders)
    }

    @Test
    fun `a condition on the run type needs the run to be in that league`() {
        assertEquals(listOf("Ann"), fire(ScoreRule("a", condition = RunIs("hungry-hermits"))).holders)
        assertEquals("the run is in hungry-hermits, not metro-mayhem", fire(ScoreRule("a", condition = RunIs("metro-mayhem"))).ignoredBecause)
    }

    @Test
    fun `all, any and not combine conditions`() {
        val holds = ScoreIs("x", Comparison.EQUAL, 0)
        val fails = ScoreIs("x", Comparison.EQUAL, 1)

        assertEquals(listOf("Ann"), fire(ScoreRule("a", condition = AllOf(listOf(holds, Not(fails))))).holders)
        assertEquals(listOf("Ann"), fire(ScoreRule("a", condition = AnyOf(listOf(fails, holds)))).holders)
        assertEquals(emptyList<String>(), fire(ScoreRule("a", condition = AllOf(listOf(holds, fails)))).holders)
        assertEquals(emptyList<String>(), fire(ScoreRule("a", condition = AnyOf(listOf(fails, fails)))).holders)
    }

    @Test
    fun `a rule with two effects changes the player and the dungeon together`() {
        fire(
            ruleWith(
                ScoreEffect("hh.served"),
                ScoreEffect("hh.served", target = ScoreTarget.HOLDER, holder = "\$dungeon"),
            ),
        )

        assertEquals(mapOf(("Ann" to "hh.served") to 1, ("\$dungeon" to "hh.served") to 1), scoreboard.scores)
    }

    @Test
    fun `an effect takes the rule's target and track unless it names its own`() {
        val rule = ScoreRule(target = ScoreTarget.RUN_PLAYERS, track = false, effects = listOf(ScoreEffect("hh.a"), ScoreEffect("hh.b", track = true)))

        fire(rule)

        assertEquals(setOf("hh.b"), stored.map { it.key }.toSet())
        assertEquals(setOf("Ann", "Bob"), scoreboard.scores.keys.map { it.first }.toSet())
    }

    @Test
    fun `an effect can have its own radius for the players near the block`() {
        var asked: Int? = 0
        val rule = ScoreRule(effects = listOf(ScoreEffect("hh.a", target = ScoreTarget.NEARBY_PLAYERS, radius = 5)))

        engine.fire(rule, FireRequest.ANONYMOUS) { radius -> asked = radius; listOf("Cy") }

        assertEquals(5, asked)
    }

    @Test
    fun `reset clears the score`() {
        scoreboard.scores["Ann" to "hh.served"] = 9

        fire(ScoreRule("hh.served", ScoreOperation.RESET))

        assertNull(score("Ann", "hh.served"))
    }

    @Test
    fun `min keeps the lower value and max keeps the higher one`() {
        scoreboard.scores["Ann" to "hh.low"] = 8
        scoreboard.scores["Ann" to "hh.high"] = 2

        fire(ruleWith(ScoreEffect("hh.low", ScoreOperation.MIN, 5), ScoreEffect("hh.high", ScoreOperation.MAX, 5)))

        assertEquals(listOf(5, 5), listOf(score("Ann", "hh.low"), score("Ann", "hh.high")))
    }

    @Test
    fun `copy sets a score from another score and add-from adds it`() {
        scoreboard.scores["\$dungeon" to "hh.total"] = 7
        scoreboard.scores["Ann" to "hh.sum"] = 1

        fire(
            ruleWith(
                ScoreEffect("hh.copy", ScoreOperation.COPY, from = ScoreSource("hh.total", "\$dungeon")),
                ScoreEffect("hh.sum", ScoreOperation.ADD_FROM, from = ScoreSource("hh.total", "\$dungeon")),
            ),
        )

        assertEquals(listOf(7, 8), listOf(score("Ann", "hh.copy"), score("Ann", "hh.sum")))
    }

    @Test
    fun `a source without a holder reads the score of the player being credited`() {
        scoreboard.scores["Ann" to "hh.base"] = 4

        fire(ScoreRule(effects = listOf(ScoreEffect("hh.copy", ScoreOperation.COPY, from = ScoreSource("hh.base")))))

        assertEquals(4, score("Ann", "hh.copy"))
    }

    @Test
    fun `an effect's condition sees what the effects before it did`() {
        fire(
            ruleWith(
                ScoreEffect("hh.step", ScoreOperation.SET, 5),
                ScoreEffect("hh.after", condition = ScoreIs("hh.step", Comparison.EQUAL, 5)),
            ),
        )

        assertEquals(1, score("Ann", "hh.after"))
    }

    @Test
    fun `the rule's condition is checked before any effect changes anything`() {
        fire(
            ruleWith(
                ScoreEffect("hh.step", ScoreOperation.SET, 5),
                ScoreEffect("hh.after"),
                condition = ScoreIs("hh.step", Comparison.EQUAL, 0),
            ),
        )

        assertEquals(1, score("Ann", "hh.after"))
    }

    @Test
    fun `an effect whose condition fails is skipped while the others still apply`() {
        fire(ruleWith(ScoreEffect("hh.skipped", condition = ScoreIs("x", Comparison.EQUAL, 1)), ScoreEffect("hh.kept")))

        assertEquals(mapOf(("Ann" to "hh.kept") to 1), scoreboard.scores)
    }

    @Test
    fun `a tracked objective stores the score it ended with`() {
        fire(ruleWith(ScoreEffect("hh.served", ScoreOperation.SET, 5), ScoreEffect("hh.served", ScoreOperation.ADD, 2)))

        assertEquals(listOf(7), stored.map { it.value!!.toInt() })
    }

    @Test
    fun `once per run lets the block fire a single time`() {
        val rule = ScoreRule("hh.first", once = Once.PER_RUN)

        fire(rule)
        val second = fire(rule)

        assertEquals("it already fired in this run", second.ignoredBecause)
        assertEquals(1, score("Ann", "hh.first"))
    }

    @Test
    fun `once per run is forgotten when a new run starts`() {
        val rule = ScoreRule("hh.first", once = Once.PER_RUN)
        fire(rule)

        RunContext.runId = "another-run"
        fire(rule)

        assertEquals(2, score("Ann", "hh.first"))
    }

    @Test
    fun `once per run is tracked for each block`() {
        val rule = ScoreRule("hh.first", once = Once.PER_RUN)

        fire(rule)
        engine.fire(rule, FireRequest("block-2", 0)) { emptyList() }

        assertEquals(2, score("Ann", "hh.first"))
    }

    @Test
    fun `once per player credits every player a single time`() {
        val rule = ScoreRule("hh.first", target = ScoreTarget.NEARBY_PLAYERS, once = Once.PER_PLAYER)

        fire(rule, nearby = listOf("Ann"))
        fire(rule, nearby = listOf("Ann", "Bob"))

        assertEquals(mapOf(("Ann" to "hh.first") to 1, ("Bob" to "hh.first") to 1), scoreboard.scores)
    }

    @Test
    fun `a player cooldown makes a player wait while others are credited`() {
        val rule = ScoreRule("hh.tip", target = ScoreTarget.NEARBY_PLAYERS, playerCooldownTicks = 100)

        fire(rule, tick = 0, nearby = listOf("Ann"))
        fire(rule, tick = 50, nearby = listOf("Ann", "Bob"))
        fire(rule, tick = 100, nearby = listOf("Ann"))

        assertEquals(listOf(2, 1), listOf(score("Ann", "hh.tip"), score("Bob", "hh.tip")))
    }

    @Test
    fun `a test fires despite once and does not use it up`() {
        val rule = ScoreRule("hh.first", once = Once.PER_RUN)

        fire(rule, mode = FireMode.TEST)
        fire(rule, mode = FireMode.TEST)
        val real = fire(rule)

        assertEquals(listOf("Ann"), real.holders)
        assertEquals(3, score("Ann", "hh.first"))
    }

    @Test
    fun `the fired condition sees whether the block fired in this run`() {
        val rule = ScoreRule("hh.again", condition = AlreadyFired())
        val first = ScoreRule("hh.first")

        assertEquals(emptyList<String>(), fire(rule).holders)
        fire(first)
        assertEquals(listOf("Ann"), fire(rule).holders)
    }

    @Test
    fun `not fired lets a block do something only the first time`() {
        val rule = ScoreRule("hh.first", condition = Not(AlreadyFired(FiredScope.PLAYER)))

        fire(rule)
        fire(rule)

        assertEquals(1, score("Ann", "hh.first"))
    }

    @Test
    fun `the ledger can be cleared`() {
        val rule = ScoreRule("hh.first", once = Once.PER_RUN)
        fire(rule)

        engine.ledger.clear()
        fire(rule)

        assertTrue(score("Ann", "hh.first") == 2)
    }

    @Test
    fun `a block stores an event for each player it credits`() {
        val rule = ScoreRule("hh.served", target = ScoreTarget.RUN_PLAYERS, events = listOf(RuleEvent("hh-served", count = 2, metadata = mapOf("dish" to "soup"))))

        engine.fire(rule, FireRequest("block-1", 0, x = 1.5, y = 2.5, z = 3.5)) { emptyList() }

        assertEquals(
            listOf(
                Event(name = "hh-served", player = "Ann", count = 2, x = 1.5, y = 2.5, z = 3.5, metadata = mapOf("dish" to "soup", "source" to "score-block", "block" to "block-1")),
                Event(name = "hh-served", player = "Bob", count = 2, x = 1.5, y = 2.5, z = 3.5, metadata = mapOf("dish" to "soup", "source" to "score-block", "block" to "block-1")),
            ),
            outputs.events,
        )
    }

    @Test
    fun `a block that only stores an event changes no score`() {
        fire(ScoreRule(events = listOf(RuleEvent("hh-opened"))))

        assertEquals(listOf("hh-opened" to "Ann"), outputs.events.map { it.name to it.player })
        assertEquals(emptyMap<Pair<String, String>, Int>(), scoreboard.scores)
    }

    @Test
    fun `an event that is not per player is stored once for the block`() {
        fire(ScoreRule("hh.served", target = ScoreTarget.RUN_PLAYERS, events = listOf(RuleEvent("hh-served", perPlayer = false))))

        assertEquals(listOf("@"), outputs.events.map { it.player })
    }

    @Test
    fun `a block that credits only a holder stores its event for the block`() {
        fire(ScoreRule("hh.day", target = ScoreTarget.HOLDER, holder = "\$game", events = listOf(RuleEvent("hh-day"))))

        assertEquals(listOf("@"), outputs.events.map { it.player })
    }

    @Test
    fun `no event is stored when nobody is credited`() {
        scoreboard.scores["Ann" to "x"] = 5

        fire(ScoreRule("a", condition = ScoreIs("x", Comparison.EQUAL, 0), events = listOf(RuleEvent("never"))))

        assertEquals(emptyList<Event>(), outputs.events)
    }

    @Test
    fun `a test sends the messages but stores no event and grants no advancement`() {
        val rule = ScoreRule("a", messages = listOf("hi"), events = listOf(RuleEvent("e")), advancements = listOf(RuleAdvancement("hh:start")))

        val result = fire(rule, mode = FireMode.TEST)

        assertEquals(listOf(listOf("Ann" to "hi"), emptyList(), emptyList()), listOf(outputs.told, outputs.events, outputs.granted))
        assertEquals(listOf("skipped in a test: event e", "skipped in a test: advancement hh:start"), result.notes)
    }

    @Test
    fun `a message names the player and goes to players only`() {
        fire(ScoreRule("hh.served", target = ScoreTarget.RUN_PLAYERS, messages = listOf("&aWell done {player}")))
        fire(ScoreRule("hh.day", target = ScoreTarget.HOLDER, holder = "\$game", messages = listOf("not sent")))

        assertEquals(listOf("Ann" to "&aWell done Ann", "Bob" to "&aWell done Bob"), outputs.told)
    }

    @Test
    fun `an advancement is granted to every credited player`() {
        fire(ScoreRule("hh.served", target = ScoreTarget.RUN_PLAYERS, advancements = listOf(RuleAdvancement("hh:cook", "served"))))

        assertEquals(listOf(Triple("Ann", "hh:cook", "served"), Triple("Bob", "hh:cook", "served")), outputs.granted)
    }

    @Test
    fun `remove-from, multiply and modulo use the from score`() {
        scoreboard.scores["Ann" to "hh.a"] = 10
        scoreboard.scores["Ann" to "hh.b"] = 3
        scoreboard.scores["Ann" to "hh.c"] = 10
        scoreboard.scores["\$game" to "hh.k"] = 4

        fire(
            ruleWith(
                ScoreEffect("hh.a", ScoreOperation.REMOVE_FROM, from = ScoreSource("hh.k", "\$game")),
                ScoreEffect("hh.b", ScoreOperation.MULTIPLY, from = ScoreSource("hh.k", "\$game")),
                ScoreEffect("hh.c", ScoreOperation.MODULO, from = ScoreSource("hh.k", "\$game")),
            ),
        )

        assertEquals(listOf(6, 12, 2), listOf(score("Ann", "hh.a"), score("Ann", "hh.b"), score("Ann", "hh.c")))
    }

    @Test
    fun `modulo by 0 changes nothing and a negative score keeps vanilla's sign`() {
        scoreboard.scores["Ann" to "hh.a"] = 7
        scoreboard.scores["Ann" to "hh.b"] = -7
        scoreboard.scores["\$game" to "hh.three"] = 3

        fire(
            ruleWith(
                ScoreEffect("hh.a", ScoreOperation.MODULO, from = ScoreSource("hh.zero", "\$game")),
                ScoreEffect("hh.b", ScoreOperation.MODULO, from = ScoreSource("hh.three", "\$game")),
            ),
        )

        assertEquals(listOf(7, 2), listOf(score("Ann", "hh.a"), score("Ann", "hh.b")))
    }

    @Test
    fun `the nearest player is the first one near the block`() {
        fire(ScoreRule("hh.nearest", target = ScoreTarget.NEAREST_PLAYER), nearby = listOf("Cy", "Ann"))

        assertEquals(mapOf(("Cy" to "hh.nearest") to 1), scoreboard.scores)
    }

    @Test
    fun `a selector credits the online players with a tag, nearest first, up to its limit`() {
        players.tags += setOf("Bob" to "cook", "Cy" to "cook")
        val selector = PlayerSelector(tag = "cook", limit = 1)

        fire(ScoreRule("hh.cooked", target = ScoreTarget.SELECTOR, selector = selector), nearby = listOf("Ann", "Bob", "Cy"))

        assertEquals(mapOf(("Bob" to "hh.cooked") to 1), scoreboard.scores)
    }

    @Test
    fun `a selector can take the furthest players and leave out a tag or team`() {
        players.tags += "Ann" to "staff"
        players.teams += "Cy" to "red"
        val selector = PlayerSelector(notTag = "staff", notTeam = "red", sort = SelectorSort.FURTHEST)

        fire(ScoreRule("hh.x", target = ScoreTarget.SELECTOR, selector = selector), nearby = listOf("Ann", "Bob", "Cy", "Di"))

        assertEquals(setOf("Bob", "Di"), scoreboard.scores.keys.map { it.first }.toSet())
    }

    @Test
    fun `a random selector with a limit picks one of the matching players`() {
        val selector = PlayerSelector(sort = SelectorSort.RANDOM, limit = 1)

        fire(ScoreRule("hh.x", target = ScoreTarget.SELECTOR, selector = selector), nearby = listOf("Ann", "Bob", "Cy"))

        assertEquals(1, scoreboard.scores.size)
    }

    @Test
    fun `a selector without a radius asks for every online player`() {
        var asked: Int? = 0
        val rule = ScoreRule("hh.x", target = ScoreTarget.SELECTOR, selector = PlayerSelector())

        engine.fire(rule, FireRequest.ANONYMOUS) { radius -> asked = radius; emptyList() }

        assertNull(asked)
    }

    @Test
    fun `an effect can credit named holders as well as the players it credits`() {
        val rule = ScoreRule(target = ScoreTarget.RUN_PLAYERS, effects = listOf(ScoreEffect("hh.served", also = listOf("\$dungeon"))))

        fire(rule)

        assertEquals(listOf(1, 1, 2), listOf(score("Ann", "hh.served"), score("Bob", "hh.served"), score("\$dungeon", "hh.served")))
    }

    @Test
    fun `the block fires at most as often as its limit in a run`() {
        val rule = ScoreRule("hh.x", maxFires = 2)

        val results = (1..3).map { fire(rule) }

        assertEquals(listOf(null, null, "it already fired 2 times in this run"), results.map { it.ignoredBecause })
    }

    @Test
    fun `a player is credited at most as often as the player limit`() {
        val rule = ScoreRule("hh.x", target = ScoreTarget.NEARBY_PLAYERS, maxFiresPerPlayer = 1)

        fire(rule, nearby = listOf("Ann"))
        fire(rule, nearby = listOf("Ann", "Bob"))

        assertEquals(mapOf(("Ann" to "hh.x") to 1, ("Bob" to "hh.x") to 1), scoreboard.scores)
    }
}
