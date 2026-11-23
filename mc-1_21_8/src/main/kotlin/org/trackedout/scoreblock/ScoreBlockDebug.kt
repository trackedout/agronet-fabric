package org.trackedout.scoreblock

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import org.slf4j.LoggerFactory
import org.trackedout.scoreblock.net.ActivityKind
import org.trackedout.scoreblock.net.ScoreBlockActivity
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** What happened when a score block was asked to fire. [message] says why, for the people who watch the block. */
data class FireReport(val fired: Boolean, val message: String)

/**
 * Tells the players who watch score blocks (`/score-block debug on`, or the debug key of the client mod) what the
 * blocks do. A player with the client mod gets a [ScoreBlockActivity], which the client shows as a chat line and a
 * highlight on the block. Any other player gets the chat line. The server log gets the same lines when logging is on
 * (`/score-block debug log on`).
 */
object ScoreBlockDebug {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val watchers: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    @Volatile
    var logging = false

    fun isWatching(player: ServerPlayerEntity): Boolean = player.uuid in watchers

    fun watch(player: ServerPlayerEntity, enabled: Boolean) {
        if (enabled) watchers.add(player.uuid) else watchers.remove(player.uuid)
    }

    fun signal(world: ServerWorld, pos: BlockPos, powered: Boolean) {
        announce(world, ScoreBlockActivity(pos, if (powered) ActivityKind.SIGNAL_ON else ActivityKind.SIGNAL_OFF, ""))
    }

    fun fired(world: ServerWorld, pos: BlockPos, report: FireReport) {
        announce(world, ScoreBlockActivity(pos, if (report.fired) ActivityKind.FIRED else ActivityKind.NOT_FIRED, report.message))
    }

    private fun announce(world: ServerWorld, activity: ScoreBlockActivity) {
        if (logging) {
            logger.info("[score-block debug] ${activity.line()}")
        }
        world.players.filter(::isWatching).forEach { show(it, activity) }
    }

    private fun show(player: ServerPlayerEntity, activity: ScoreBlockActivity) {
        if (ServerPlayNetworking.canSend(player, ScoreBlockActivity.ID)) {
            ServerPlayNetworking.send(player, activity)
        } else {
            player.sendMessage(Text.literal(activity.line()).formatted(Formatting.GRAY), false)
        }
    }
}
