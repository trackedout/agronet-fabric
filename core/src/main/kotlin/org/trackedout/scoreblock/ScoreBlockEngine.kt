package org.trackedout.scoreblock

import org.slf4j.LoggerFactory
import org.trackedout.AsyncRunner
import org.trackedout.RunContext
import org.trackedout.run.ScorePublisher
import org.trackedout.run.ScoreboardAccess
import org.trackedout.scoreblock.rule.ConditionEnvironment
import org.trackedout.scoreblock.rule.FiredScope
import org.trackedout.scoreblock.rule.GameFlag
import org.trackedout.scoreblock.rule.Once
import org.trackedout.scoreblock.rule.ResolvedEffect
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreTarget

/** One score that a fire set */
data class ScoreChange(val holder: String, val objective: String, val score: Int)

/**
 * What firing a rule did. [ignoredBecause] is set when nothing changed, and then [changes] is empty.
 */
data class FireResult(val changes: List<ScoreChange> = emptyList(), val ignoredBecause: String? = null) {
    val holders: List<String> get() = changes.map { it.holder }.distinct()

    fun describe(): String = changes.joinToString { "${it.holder} ${it.objective}=${it.score}" }
}

/** A test fires the block without using up its `once` and without waiting for a cooldown */
enum class FireMode { NORMAL, TEST }

/** Which block fires, and when. [blockKey] tells blocks apart, for what the [RunLedger] remembers. */
data class FireRequest(val blockKey: String, val tick: Long, val mode: FireMode = FireMode.NORMAL) {
    companion object {
        val ANONYMOUS = FireRequest("", 0)
    }
}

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
    private val async: AsyncRunner,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /** Fires [rule]. [nearbyPlayers] is only asked for when an effect credits the players near the block. */
    fun fire(rule: ScoreRule, request: FireRequest = FireRequest.ANONYMOUS, nearbyPlayers: (radius: Int) -> List<String>): FireResult {
        val problem = rule.problem()
        if (problem != null) {
            logger.warn("Score block ignored, its rule is not valid: $problem")
            return ignored("its rule is not valid: $problem")
        }

        val counting = request.mode == FireMode.NORMAL
        if (counting && rule.once == Once.PER_RUN && ledger.blockFired(request.blockKey)) {
            return ignored("it already fired in this run")
        }

        val effects = rule.resolvedEffects()
        val nearbyByRadius = mutableMapOf<Int, List<String>>()
        val candidates = effects.map { effect -> holdersOf(effect) { nearbyByRadius.getOrPut(it, { nearbyPlayers(it) }) } }
        val everyone = candidates.flatten().distinct()
        if (everyone.isEmpty()) {
            val targets = effects.map { it.target.name.lowercase().replace('_', '-') }.distinct().joinToString()
            logger.info("Score block has nobody to credit (target $targets)")
            return ignored("nobody to credit for target $targets")
        }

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
                    changes += apply(effect, holder)
                } else {
                    skipped += failure
                }
            }
        }
        if (changes.isEmpty()) {
            return ignored(skipped.distinct().joinToString("; "))
        }

        if (counting) {
            ledger.recordFire(request.blockKey, changes.map { it.holder }.distinct(), request.tick)
        }
        logger.info("Score block changed ${changes.joinToString { "${it.holder} ${it.objective}=${it.score}" }}")
        publishTracked(effects, changes)
        return FireResult(changes)
    }

    private fun ignored(reason: String) = FireResult(ignoredBecause = reason)

    private fun refusal(rule: ScoreRule, holder: String, request: FireRequest, environment: ConditionEnvironment): String? {
        if (request.mode == FireMode.NORMAL) {
            if (rule.once == Once.PER_PLAYER && ledger.playerFired(request.blockKey, holder)) {
                return "$holder was already credited in this run"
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

    private fun holdersOf(effect: ResolvedEffect, nearbyPlayers: (radius: Int) -> List<String>): List<String> = when (effect.target) {
        ScoreTarget.CLAIM_OWNER -> listOfNotNull(RunContext.claimOwner)
        ScoreTarget.RUN_PLAYERS -> RunContext.runPlayers.sorted()
        ScoreTarget.NEARBY_PLAYERS -> nearbyPlayers(effect.radius)
        ScoreTarget.HOLDER -> listOf(effect.holder)
    }

    private fun apply(effect: ResolvedEffect, holder: String): ScoreChange {
        scoreboard.createObjective(effect.objective)
        if (effect.track) {
            tracked.add(effect.objective)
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
