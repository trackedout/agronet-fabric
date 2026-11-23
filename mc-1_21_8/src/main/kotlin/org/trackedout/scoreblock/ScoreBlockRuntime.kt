package org.trackedout.scoreblock

import net.minecraft.server.MinecraftServer
import net.minecraft.util.WorldSavePath
import org.trackedout.AsyncRunner
import org.trackedout.VanillaScoreboard
import org.trackedout.run.ScorePublisher

private const val TRACKED_OBJECTIVES_FILE = "data/agronet-tracked-objectives.json"

/**
 * What score blocks need from the running server. Blocks are registered before the server exists, so they find this
 * here once it has started. Blocks that fire earlier do nothing.
 */
object ScoreBlockRuntime {
    @Volatile
    var engine: ScoreBlockEngine? = null
        private set

    @Volatile
    var tracked: TrackedObjectives? = null
        private set

    @Volatile
    var scoreSync: TrackedScoreSync? = null
        private set

    fun start(server: MinecraftServer, publisher: ScorePublisher, async: AsyncRunner, outputs: RuleOutputs) {
        val scoreboard = VanillaScoreboard(server.scoreboard)
        // Inside the world's directory, so that the objectives travel with a snapshot of the world
        val trackedObjectives = TrackedObjectives(server.getSavePath(WorldSavePath.ROOT).resolve(TRACKED_OBJECTIVES_FILE))
        tracked = trackedObjectives
        engine = ScoreBlockEngine(scoreboard, publisher, trackedObjectives, VanillaPlayerFacts(server), outputs = outputs, async = async)
        scoreSync = TrackedScoreSync(scoreboard, publisher, trackedObjectives, async)
    }
}
