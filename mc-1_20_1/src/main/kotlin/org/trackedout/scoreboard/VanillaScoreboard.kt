package org.trackedout.scoreboard

import net.minecraft.scoreboard.Scoreboard
import org.trackedout.run.ScoreboardAccess

class VanillaScoreboard(private val scoreboard: Scoreboard) : ScoreboardAccess {
    override fun hasObjective(name: String) = scoreboard.getObjective(name) != null

    override fun setScore(holder: String, objective: String, value: Int) {
        scoreboard.getPlayerScore(holder, scoreboard.getObjective(objective)).score = value
    }
}
