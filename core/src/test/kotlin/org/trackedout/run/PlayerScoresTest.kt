package org.trackedout.run

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.trackedout.client.models.Score
import java.math.BigDecimal

class PlayerScoresTest {
    private fun score(key: String, value: Int = 1) = Score(player = "Ann", slug = "do2-s2-comp", key = key, value = BigDecimal(value))

    private class FakeScoreboard(private val objectives: Set<String>) : ScoreboardAccess {
        val set = mutableListOf<Triple<String, String, Int>>()
        override fun hasObjective(name: String) = name in objectives
        override fun scoreOf(holder: String, objective: String): Int? = null
        override fun createObjective(name: String) = Unit
        override fun setScore(holder: String, objective: String, value: Int) {
            set += Triple(holder, objective, value)
        }
    }

    @Test
    fun `scoreboards leave out advancements, leaderboards and inventory copies`() {
        val scores = PlayerScores(
            listOf(
                score("do2.stats.kills", 4), score("advancement-dungeon/start#reached"), score("leaderboard-wins"),
                score("do2.inventory.shards"), score(" "),
            )
        )

        assertEquals(listOf("do2.stats.kills"), scores.scoreboards.map { it.key })
    }

    @Test
    fun `an advancement key is a path and criterion in the do2 namespace`() {
        val scores = PlayerScores(listOf(score("advancement-dungeon/start#reached")))

        assertEquals(listOf(AdvancementCriterion("do2", "dungeon/start", "reached")), scores.advancements)
    }

    @Test
    fun `an advancement key with three parts names its namespace`() {
        val scores = PlayerScores(listOf(score("advancement-minecraft#story/mine_stone#has_pickaxe")))

        assertEquals(listOf(AdvancementCriterion("minecraft", "story/mine_stone", "has_pickaxe")), scores.advancements)
    }

    @Test
    fun `advancements that are not obtained, hidden or malformed are left out`() {
        val scores = PlayerScores(
            listOf(
                score("advancement-dungeon/start#reached", 0), score("advancement-visible/root#a"),
                score("advancement-utility/hidden#a"), score("advancement-no-criterion"),
            )
        )

        assertEquals(emptyList<AdvancementCriterion>(), scores.advancements)
    }

    @Test
    fun `applying sets scores for objectives that exist and skips the rest`() {
        val scoreboard = FakeScoreboard(setOf("do2.stats.kills"))

        PlayerScores(listOf(score("do2.stats.kills", 4), score("do2.stats.unknown", 9))).applyTo(scoreboard, "Ann")

        assertEquals(listOf(Triple("Ann", "do2.stats.kills", 4)), scoreboard.set)
    }
}
