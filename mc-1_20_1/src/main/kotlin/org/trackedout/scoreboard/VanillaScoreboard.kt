package org.trackedout.scoreboard

import net.minecraft.scoreboard.ScoreboardCriterion
import net.minecraft.scoreboard.Scoreboard
import net.minecraft.text.Text
import org.trackedout.run.ScoreboardAccess

class VanillaScoreboard(private val scoreboard: Scoreboard) : ScoreboardAccess {
    override fun hasObjective(name: String) = scoreboard.getObjective(name) != null

    override fun scoreOf(holder: String, objective: String): Int? {
        val found = scoreboard.getObjective(objective) ?: return null
        return if (scoreboard.playerHasObjective(holder, found)) scoreboard.getPlayerScore(holder, found).score else null
    }

    override fun setScore(holder: String, objective: String, value: Int) {
        scoreboard.getPlayerScore(holder, scoreboard.getObjective(objective)).score = value
    }

    override fun createObjective(name: String) {
        if (!hasObjective(name)) {
            scoreboard.addObjective(name, ScoreboardCriterion.DUMMY, Text.literal(name), ScoreboardCriterion.RenderType.INTEGER)
        }
    }
}
