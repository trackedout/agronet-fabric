package org.trackedout.run

import org.slf4j.LoggerFactory
import org.trackedout.client.models.Score

private const val ADVANCEMENT_PREFIX = "advancement-"
private const val LEADERBOARD_PREFIX = "leaderboard-"
private const val INVENTORY_PREFIX = "do2.inventory."
private const val DEFAULT_ADVANCEMENT_NAMESPACE = "do2"
private const val CRITERION_SEPARATOR = "#"

/** What the game's scoreboard offers, so that scores can be applied without Minecraft types */
interface ScoreboardAccess {
    fun hasObjective(name: String): Boolean

    /** Null when the objective does not exist or the holder has no score in it */
    fun scoreOf(holder: String, objective: String): Int?

    fun setScore(holder: String, objective: String, value: Int)

    /** Clears the score. A platform that cannot clear one sets it to 0. */
    fun resetScore(holder: String, objective: String) = setScore(holder, objective, 0)

    /** Does nothing when the objective exists */
    fun createObjective(name: String)
}

/** One obtained criterion of an advancement, `do2:dungeon/start` criterion `reached` is namespace `do2`, path `dungeon/start` */
data class AdvancementCriterion(val namespace: String, val path: String, val criterion: String)

/** The scores dunga-dunga stores for a player in one league namespace */
class PlayerScores(private val results: List<Score>) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /**
     * A namespace also holds scores that are not scoreboards: advancements (applied separately), the shard balance
     * and leaderboard copies (lobby side).
     */
    val scoreboards: List<Score> = results.filter { isScoreboard(it.key!!) }

    val advancements: List<AdvancementCriterion> = results
        .filter { it.key!!.startsWith(ADVANCEMENT_PREFIX) }
        .map { it.key!!.removePrefix(ADVANCEMENT_PREFIX) to it.value!!.toInt() }
        .filter { (key, value) -> value > 0 && isCriterionKey(key) }
        .map { (key, _) -> parseCriterion(key) }

    /** Sets every scoreboard score of this player that the server has an objective for */
    fun applyTo(scoreboard: ScoreboardAccess, playerName: String) {
        scoreboards.forEach {
            if (!scoreboard.hasObjective(it.key!!)) {
                logger.warn("Skipping score '${it.key}' for $playerName: this server has no such objective")
                return@forEach
            }
            scoreboard.setScore(playerName, it.key!!, it.value!!.toInt())
        }
    }

    private fun isScoreboard(key: String): Boolean =
        key.isNotBlank() &&
            !key.startsWith(ADVANCEMENT_PREFIX) &&
            !key.startsWith(LEADERBOARD_PREFIX) &&
            !key.startsWith(INVENTORY_PREFIX)

    private fun isCriterionKey(key: String): Boolean =
        key.isNotBlank() && key.contains(CRITERION_SEPARATOR) && !key.contains("visible") && !key.contains("utility")

    // `path#criterion`, or `namespace#path#criterion` for an advancement outside the do2 namespace
    private fun parseCriterion(key: String): AdvancementCriterion {
        val parts = key.split(CRITERION_SEPARATOR)
        return if (parts.size == 3) {
            AdvancementCriterion(namespace = parts[0], path = parts[1], criterion = parts[2])
        } else {
            AdvancementCriterion(namespace = DEFAULT_ADVANCEMENT_NAMESPACE, path = parts[0], criterion = parts[1])
        }
    }
}
