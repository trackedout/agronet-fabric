package org.trackedout.scoreblock

import org.trackedout.AsyncRunner
import org.trackedout.RunContext
import org.trackedout.run.ScorePublisher
import org.trackedout.run.ScoreboardAccess

/** Stores a player's tracked scores, for when they leave. It backs up what each score block stored as it fired. */
class TrackedScoreSync(
    private val scoreboard: ScoreboardAccess,
    private val publisher: ScorePublisher,
    private val tracked: TrackedObjectives,
    private val async: AsyncRunner,
) {
    /** Reads the scores now, on the calling thread, and stores them without blocking it */
    fun sync(playerName: String) {
        val slug = RunContext.scoreSlug() ?: return
        val scores = tracked.all().mapNotNull { objective -> scoreboard.scoreOf(playerName, objective)?.let { objective to it } }.toMap()
        async.run { publisher.publish(playerName, slug, scores) }
    }
}
