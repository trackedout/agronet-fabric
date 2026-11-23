package org.trackedout.run

import org.slf4j.LoggerFactory
import org.trackedout.RunContext
import org.trackedout.client.models.Score

private const val SCORES_PER_REQUEST = 100

/** Stores scores in dunga-dunga under a league's namespace */
class ScorePublisher(private val postScores: (List<Score>) -> Unit) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /**
     * Stores [values] (objective to score) of [holder], a player or a named holder such as `$game`.
     * The API takes a bounded number of scores per request, so a long list is sent in several.
     */
    fun publish(holder: String, slug: String, values: Map<String, Int>) {
        if (values.isEmpty()) {
            logger.info("$holder has no scores to store")
            return
        }

        val metadata = mapOf("run-id" to RunContext.runId)
        values.entries.chunked(SCORES_PER_REQUEST).forEach { chunk ->
            logger.info("Storing ${chunk.size} scores for $holder in $slug")
            postScores(
                chunk.map {
                    Score(player = holder, slug = slug, key = it.key, value = it.value.toBigDecimal(), metadata = metadata)
                }
            )
        }
        logger.info("Stored ${values.size} scores for $holder in $slug (run ${RunContext.runId})")
    }
}
