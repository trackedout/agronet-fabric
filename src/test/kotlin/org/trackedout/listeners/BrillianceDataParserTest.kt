package org.trackedout.listeners

import org.junit.jupiter.api.Test
import org.trackedout.data.BrillianceScoreboardDescription
import org.trackedout.scoreboard.json

class BrillianceDataParserTest {
    val scoreboardsJsonPath = "data/brilliance-data/scoreboards.json"

    @Test
    fun `scoreboards data parsing`() {
        val scoreboardData = this::class.java.classLoader.getResourceAsStream(scoreboardsJsonPath)!!.bufferedReader().use { it.readText() }
        json.decodeFromString<Map<String, BrillianceScoreboardDescription>>(scoreboardData)
        println("Successfully parsed scoreboards.json")
    }
}
