package org.trackedout.run

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.trackedout.RunContext
import org.trackedout.client.models.Score

class ScorePublisherTest {
    private val requests = mutableListOf<List<Score>>()
    private val publisher = ScorePublisher { requests += it }
    private val originalRunId = RunContext.runId

    @AfterEach
    fun reset() {
        RunContext.runId = originalRunId
    }

    @Test
    fun `scores are stored for the holder in the league namespace with the run id`() {
        RunContext.runId = "run-7"

        publisher.publish("Ann", "hungry-hermits", mapOf("hh.served" to 3))

        val score = requests.single().single()
        assertEquals("Ann", score.player)
        assertEquals("hungry-hermits", score.slug)
        assertEquals("hh.served", score.key)
        assertEquals(3, score.value!!.toInt())
        assertEquals(mapOf("run-id" to "run-7"), score.metadata)
    }

    @Test
    fun `a named holder is stored like a player`() {
        publisher.publish("\$game", "hungry-hermits", mapOf("hh.day" to 2))

        assertEquals("\$game", requests.single().single().player)
    }

    @Test
    fun `no scores means no request`() {
        publisher.publish("Ann", "hungry-hermits", emptyMap())

        assertEquals(0, requests.size)
    }

    @Test
    fun `scores are sent in requests of at most 100`() {
        publisher.publish("Ann", "hungry-hermits", (1..250).associate { "hh.score$it" to it })

        assertEquals(listOf(100, 100, 50), requests.map { it.size })
    }
}
