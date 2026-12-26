package org.trackedout.run

import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("Agronet")

/**
 * Sets the scores a league's `initRunWithScores` names (holder to objective to value), such as the `$dungeon`
 * config that turns zones off. Brilliance reads them when it sets the dungeon up. An objective this server does
 * not have is skipped. Setting the same values again changes nothing, so every player that joins may call it
 */
fun applyInitRunWithScores(initRunWithScores: Map<String, Map<String, Int>>?, scoreboard: ScoreboardAccess) {
    initRunWithScores?.forEach { (holder, objectives) ->
        objectives.forEach { (objective, value) ->
            if (!scoreboard.hasObjective(objective)) {
                logger.warn("Skipping initRunWithScores '$objective' for $holder: this server has no such objective")
                return@forEach
            }
            scoreboard.setScore(holder, objective, value)
            logger.info("Set $objective of $holder to $value for the start of the run")
        }
    }
}
