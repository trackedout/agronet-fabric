package org.trackedout.scoreblock

import org.slf4j.LoggerFactory
import org.trackedout.AsyncRunner
import org.trackedout.RunContext
import org.trackedout.run.ScorePublisher
import org.trackedout.run.ScoreboardAccess

/**
 * What firing a rule did. [ignoredBecause] is set when nothing changed, and then [scores] is empty.
 * [scores] holds the new score of every holder that was credited.
 */
data class FireResult(val scores: Map<String, Int> = emptyMap(), val ignoredBecause: String? = null) {
    val holders: List<String> get() = scores.keys.toList()
}

/**
 * Applies a [ScoreRule] to the scoreboard, and stores the result in dunga-dunga while a run is going.
 * A sandbox has no run, so there the score only changes on the scoreboard and testing never reaches the database.
 */
class ScoreBlockEngine(
    private val scoreboard: ScoreboardAccess,
    private val publisher: ScorePublisher,
    private val tracked: TrackedObjectives,
    private val async: AsyncRunner,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /**
     * Fires [rule]. [nearbyPlayers] is only asked for when the rule targets players near the block.
     */
    fun fire(rule: ScoreRule, nearbyPlayers: () -> List<String>): FireResult {
        val problem = rule.problem()
        if (problem != null) {
            logger.warn("Score block ignored, its rule is not valid: $problem")
            return FireResult(ignoredBecause = "its rule is not valid: $problem")
        }

        val holders = holdersOf(rule, nearbyPlayers)
        if (holders.isEmpty()) {
            logger.info("Score block for ${rule.objective} has nobody to credit (target ${rule.target})")
            return FireResult(ignoredBecause = "nobody to credit for target ${rule.target.name.lowercase().replace('_', '-')}")
        }

        scoreboard.createObjective(rule.objective)
        if (rule.track) {
            tracked.add(rule.objective)
        }

        val updated = holders.associateWith { holder -> newScore(rule, scoreboard.scoreOf(holder, rule.objective) ?: 0) }
        updated.forEach { (holder, score) -> scoreboard.setScore(holder, rule.objective, score) }
        logger.info("Score block ${rule.operation} ${rule.amount} on ${rule.objective} for $holders: $updated")

        if (rule.track) {
            publish(rule.objective, updated)
        }
        return FireResult(updated)
    }

    private fun holdersOf(rule: ScoreRule, nearbyPlayers: () -> List<String>): List<String> = when (rule.target) {
        ScoreTarget.CLAIM_OWNER -> listOfNotNull(RunContext.claimOwner)
        ScoreTarget.RUN_PLAYERS -> RunContext.runPlayers.sorted()
        ScoreTarget.NEARBY_PLAYERS -> nearbyPlayers()
        ScoreTarget.HOLDER -> listOf(rule.holder)
    }

    private fun newScore(rule: ScoreRule, current: Int): Int = when (rule.operation) {
        ScoreOperation.ADD -> current + rule.amount
        ScoreOperation.REMOVE -> current - rule.amount
        ScoreOperation.SET -> rule.amount
    }

    private fun publish(objective: String, scores: Map<String, Int>) {
        val slug = RunContext.scoreSlug() ?: return
        async.run { scores.forEach { (holder, score) -> publisher.publish(holder, slug, mapOf(objective to score)) } }
    }
}
