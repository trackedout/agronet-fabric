package org.trackedout

import net.minecraft.scoreboard.Scoreboard
import net.minecraft.scoreboard.ScoreboardCriterion
import net.minecraft.scoreboard.ScoreHolder
import net.minecraft.text.Text
import org.trackedout.run.ScoreboardAccess

class VanillaScoreboard(private val scoreboard: Scoreboard) : ScoreboardAccess {
    override fun hasObjective(name: String) = scoreboard.getNullableObjective(name) != null

    override fun scoreOf(holder: String, objective: String): Int? {
        val found = scoreboard.getNullableObjective(objective) ?: return null
        return scoreboard.getScore(ScoreHolder.fromName(holder), found)?.score
    }

    override fun setScore(holder: String, objective: String, value: Int) {
        val found = scoreboard.getNullableObjective(objective) ?: return
        scoreboard.getOrCreateScore(ScoreHolder.fromName(holder), found).score = value
    }

    override fun resetScore(holder: String, objective: String) {
        val found = scoreboard.getNullableObjective(objective) ?: return
        scoreboard.removeScore(ScoreHolder.fromName(holder), found)
    }

    override fun createObjective(name: String) {
        if (!hasObjective(name)) {
            scoreboard.addObjective(name, ScoreboardCriterion.DUMMY, Text.literal(name), ScoreboardCriterion.RenderType.INTEGER, true, null)
        }
    }
}
