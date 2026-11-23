package org.trackedout.scoreblock

import org.slf4j.LoggerFactory
import org.trackedout.AsyncRunner
import org.trackedout.RunContext
import org.trackedout.client.models.Event
import org.trackedout.run.ScorePublisher
import org.trackedout.run.ScoreboardAccess
import org.trackedout.scoreblock.rule.ConditionEnvironment
import org.trackedout.scoreblock.rule.FiredScope
import org.trackedout.scoreblock.rule.GameFlag
import org.trackedout.scoreblock.rule.Once
import org.trackedout.scoreblock.rule.PlayerSelector
import org.trackedout.scoreblock.rule.RuleEvent
import org.trackedout.scoreblock.rule.ResolvedEffect
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.rule.SelectorSort
import kotlin.random.Random

/** One score that a fire set */
data class ScoreChange(val holder: String, val objective: String, val score: Int)

/**
 * What firing a rule did. [ignoredBecause] is set when nothing changed, and then [changes] is empty.
 */
data class FireResult(
    val changes: List<ScoreChange> = emptyList(),
    val ignoredBecause: String? = null,
    /** What the fire left out and why, for example the events of a test */
    val notes: List<String> = emptyList(),
) {
    val holders: List<String> get() = changes.map { it.holder }.distinct()

    fun describe(): String = changes.joinToString { "${it.holder} ${it.objective}=${it.score}" }
}

/** A test fires the block without using up its `once` and without waiting for a cooldown */
enum class FireMode { NORMAL, TEST }

/** Which block fires, and when. [blockKey] tells blocks apart, for what the [RunLedger] remembers. */
data class FireRequest(
    val blockKey: String,
    val tick: Long,
    val mode: FireMode = FireMode.NORMAL,
    /** Where the block is, for the events it stores */
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
) {
    companion object {
        val ANONYMOUS = FireRequest("", 0)
    }
}

private const val BLOCK_PLAYER = "@"

/**
 * Applies a [ScoreRule] to the scoreboard, and stores the result in dunga-dunga while a run is going.
 * A sandbox has no run, so there the score only changes on the scoreboard and testing never reaches the database.
 *
 * The rule's own condition, `once` and player cooldown are checked for every player or holder before the first
 * effect changes anything, so that the effects of one fire agree on who is credited. An effect's condition is
 * checked when the effect comes up, so it sees what the effects before it did.
 */
class ScoreBlockEngine(
    private val scoreboard: ScoreboardAccess,
    private val publisher: ScorePublisher,
    private val tracked: TrackedObjectives,
    private val players: PlayerFacts = PlayerFacts.Unknown,
    val ledger: RunLedger = RunLedger(),
    private val outputs: RuleOutputs = RuleOutputs.None,
    private val random: Random = Random.Default,
    private val async: AsyncRunner,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /**
     * Fires [rule]. [nearbyPlayers] is only asked for when an effect credits players by where they are. It gives the
     * online players within a radius, nearest first, or all of them when the radius is null.
     */
    fun fire(rule: ScoreRule, request: FireRequest = FireRequest.ANONYMOUS, nearbyPlayers: (radius: Int?) -> List<String>): FireResult {
        val problem = rule.problem()
        if (problem != null) {
            logger.warn("Score block ignored, its rule is not valid: $problem")
            return ignored("its rule is not valid: $problem")
        }

        val counting = request.mode == FireMode.NORMAL
        if (counting && rule.once == Once.PER_RUN && ledger.blockFired(request.blockKey)) {
            return ignored("it already fired in this run")
        }
        if (counting && rule.maxFires > 0 && ledger.blockFireCount(request.blockKey) >= rule.maxFires) {
            return ignored("it already fired ${rule.maxFires} times in this run")
        }

        val effects = rule.resolvedEffects()
        val targets = effects.ifEmpty { listOf(rule.creditTarget()) }
        val nearbyByRadius = mutableMapOf<Int?, List<String>>()
        val candidates = targets.map { target -> holdersOf(target) { nearbyByRadius.getOrPut(it, { nearbyPlayers(it) }) } }
        val everyone = candidates.flatten().distinct()
        if (everyone.isEmpty()) {
            val names = targets.map { it.target.name.lowercase().replace('_', '-') }.distinct().joinToString()
            logger.info("Score block has nobody to credit (target $names)")
            return ignored("nobody to credit for target $names")
        }
        val players = targets.indices.filter { targets[it].target != ScoreTarget.HOLDER }.flatMap { candidates[it] }.toSet()

        val environment = Environment(request)
        val refusals = everyone.associateWith { refusal(rule, it, request, environment) }
        val admitted = everyone.filter { refusals[it] == null }
        if (admitted.isEmpty()) {
            return ignored(refusals.values.filterNotNull().distinct().joinToString("; "))
        }

        val changes = mutableListOf<ScoreChange>()
        val skipped = mutableListOf<String>()
        effects.forEachIndexed { index, effect ->
            candidates[index].filter { it in admitted }.forEach { holder ->
                val failure = effect.condition?.failure(holder, environment)
                if (failure == null) {
                    changes += apply(effect, holder, request)
                    effect.also.forEach { changes += apply(effect, it, request) }
                } else {
                    skipped += failure
                }
            }
        }
        val credited = if (effects.isEmpty()) admitted else changes.map { it.holder }.distinct()
        if (credited.isEmpty()) {
            return ignored(skipped.distinct().joinToString("; "))
        }

        if (counting) {
            ledger.recordFire(request.blockKey, credited, request.tick)
        }
        logger.info("Score block credited $credited: ${changes.joinToString { "${it.holder} ${it.objective}=${it.score}" }}")
        publishTracked(effects, changes)
        val notes = deliverOutputs(rule, credited.filter { it in players }, request)
        return FireResult(changes, notes = notes)
    }

    /** Sends the messages and advancements, stores the events. Returns what a test left out. */
    private fun deliverOutputs(rule: ScoreRule, creditedPlayers: List<String>, request: FireRequest): List<String> {
        creditedPlayers.forEach { player -> rule.messages.forEach { outputs.tell(player, it.replace("{player}", player)) } }
        if (request.mode == FireMode.TEST) {
            return rule.events.map { "skipped in a test: event ${it.name}" } + rule.advancements.map { "skipped in a test: advancement ${it.id}" }
        }
        creditedPlayers.forEach { player -> rule.advancements.forEach { outputs.grantAdvancement(player, it.id, it.criterion) } }
        rule.events.forEach { event -> postEvent(event, creditedPlayers, request) }
        return emptyList()
    }

    private fun postEvent(spec: RuleEvent, creditedPlayers: List<String>, request: FireRequest) {
        val names = if (spec.perPlayer && creditedPlayers.isNotEmpty()) creditedPlayers else listOf(BLOCK_PLAYER)
        val metadata = spec.metadata + mapOf("source" to "score-block", "block" to request.blockKey)
        names.forEach { name ->
            val event = Event(name = spec.name, player = name, count = spec.count, x = request.x, y = request.y, z = request.z, metadata = metadata)
            async.run { outputs.storeEvent(event) }
        }
    }

    private fun ignored(reason: String) = FireResult(ignoredBecause = reason)

    private fun refusal(rule: ScoreRule, holder: String, request: FireRequest, environment: ConditionEnvironment): String? {
        if (request.mode == FireMode.NORMAL) {
            if (rule.once == Once.PER_PLAYER && ledger.playerFired(request.blockKey, holder)) {
                return "$holder was already credited in this run"
            }
            if (rule.maxFiresPerPlayer > 0 && ledger.playerFireCount(request.blockKey, holder) >= rule.maxFiresPerPlayer) {
                return "$holder was already credited ${rule.maxFiresPerPlayer} times in this run"
            }
            if (isCoolingDown(rule, holder, request)) {
                return "$holder is cooling down (${rule.playerCooldownTicks} ticks per player)"
            }
        }
        return rule.condition?.failure(holder, environment)
    }

    private fun isCoolingDown(rule: ScoreRule, holder: String, request: FireRequest): Boolean {
        val last = ledger.lastCreditTick(request.blockKey, holder) ?: return false
        return rule.playerCooldownTicks > 0 && request.tick - last < rule.playerCooldownTicks
    }

    private fun holdersOf(effect: ResolvedEffect, nearbyPlayers: (radius: Int?) -> List<String>): List<String> = when (effect.target) {
        ScoreTarget.CLAIM_OWNER -> listOfNotNull(RunContext.claimOwner)
        ScoreTarget.RUN_PLAYERS -> RunContext.runPlayers.sorted()
        ScoreTarget.NEARBY_PLAYERS -> nearbyPlayers(effect.radius)
        ScoreTarget.HOLDER -> listOf(effect.holder)
        ScoreTarget.NEAREST_PLAYER -> nearbyPlayers(effect.radius).take(1)
        ScoreTarget.SELECTOR -> effect.selector?.let { select(it, nearbyPlayers(it.radius)) }.orEmpty()
    }

    private fun select(selector: PlayerSelector, candidates: List<String>): List<String> {
        val matching = candidates.filter { player ->
            (selector.tag == null || players.hasTag(player, selector.tag)) &&
                (selector.notTag == null || !players.hasTag(player, selector.notTag)) &&
                (selector.team == null || players.isOnTeam(player, selector.team)) &&
                (selector.notTeam == null || !players.isOnTeam(player, selector.notTeam))
        }
        val sorted = when (selector.sort) {
            SelectorSort.NEAREST -> matching
            SelectorSort.FURTHEST -> matching.reversed()
            SelectorSort.RANDOM -> matching.shuffled(random)
        }
        return selector.limit?.let { sorted.take(it) } ?: sorted
    }

    private fun apply(effect: ResolvedEffect, holder: String, request: FireRequest): ScoreChange {
        scoreboard.createObjective(effect.objective)
        if (effect.track) {
            tracked.add(effect.objective, request.blockKey)
        }

        val current = scoreboard.scoreOf(holder, effect.objective) ?: 0
        val updated = newScore(effect, holder, current)
        if (effect.operation == ScoreOperation.RESET) {
            scoreboard.resetScore(holder, effect.objective)
        } else {
            scoreboard.setScore(holder, effect.objective, updated)
        }
        return ScoreChange(holder, effect.objective, updated)
    }

    private fun newScore(effect: ResolvedEffect, holder: String, current: Int): Int = when (effect.operation) {
        ScoreOperation.ADD -> current + effect.amount
        ScoreOperation.REMOVE -> current - effect.amount
        ScoreOperation.SET -> effect.amount
        ScoreOperation.RESET -> 0
        ScoreOperation.MIN -> minOf(current, effect.amount)
        ScoreOperation.MAX -> maxOf(current, effect.amount)
        ScoreOperation.COPY -> sourceScore(effect, holder)
        ScoreOperation.ADD_FROM -> current + sourceScore(effect, holder)
        ScoreOperation.REMOVE_FROM -> current - sourceScore(effect, holder)
        ScoreOperation.MULTIPLY -> current * sourceScore(effect, holder)
        ScoreOperation.MODULO -> sourceScore(effect, holder).let { divisor -> if (divisor == 0) current else Math.floorMod(current, divisor) }
    }

    private fun sourceScore(effect: ResolvedEffect, holder: String): Int {
        val source = effect.from ?: return 0
        return scoreboard.scoreOf(source.holder ?: holder, source.objective) ?: 0
    }

    /** Stores the score each tracked objective ended with, not what each effect did along the way */
    private fun publishTracked(effects: List<ResolvedEffect>, changes: List<ScoreChange>) {
        val slug = RunContext.scoreSlug() ?: return
        val trackedObjectives = effects.filter { it.track }.map { it.objective }.toSet()
        val finalScores = changes.filter { it.objective in trackedObjectives }.associateBy { it.holder to it.objective }.values
        async.run {
            finalScores.groupBy { it.holder }.forEach { (holder, scores) ->
                publisher.publish(holder, slug, scores.associate { it.objective to it.score })
            }
        }
    }

    private inner class Environment(private val request: FireRequest) : ConditionEnvironment {
        override fun scoreOf(holder: String, objective: String) = scoreboard.scoreOf(holder, objective) ?: 0

        override fun hasTag(player: String, tag: String) = players.hasTag(player, tag)

        override fun isOnTeam(player: String, team: String) = players.isOnTeam(player, team)

        override fun isGameFlagSet(flag: GameFlag) = when (flag) {
            GameFlag.STARTED -> RunContext.gameStarted
            GameFlag.ENDED -> RunContext.gameEnded
            GameFlag.WON -> RunContext.gameWon
        }

        override fun league() = RunContext.runLeague

        override fun hasFired(scope: FiredScope, player: String) = when (scope) {
            FiredScope.BLOCK -> ledger.blockFired(request.blockKey)
            FiredScope.PLAYER -> ledger.playerFired(request.blockKey, player)
        }
    }
}
