package org.trackedout.commands

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.context.CommandContext
import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.text.Text
import org.slf4j.LoggerFactory
import org.trackedout.AsyncRunner
import org.trackedout.GameEventLog
import org.trackedout.client.models.Event

/** `/log-event <event> [count]`: stores an event of the world in dunga-dunga, see [GameEventLog] */
class LogEventCommand(
    private val gameEvents: GameEventLog,
    private val async: AsyncRunner,
    private val onGameEnded: (MinecraftServer) -> Unit,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    fun run(context: CommandContext<ServerCommandSource>): Int {
        val source = context.source
        val name = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "event")
        val count = try {
            IntegerArgumentType.getInteger(context, "count")
        } catch (_: IllegalArgumentException) {
            1
        }
        val position = source.player?.pos ?: source.position
        val sourceName = source.name // Either "@" or the player name

        async.run {
            val event = Event(name = name, player = sourceName, x = position.x, y = position.y, z = position.z, count = count)
            try {
                gameEvents.log(event) { onGameEnded(source.server) }
                tell(source, "Sent event { event=$name, count=$count } for $sourceName to Dunga Dunga")
            } catch (e: Exception) {
                logger.error("Failed to call Events API: ${e.message}", e)
                tell(source, "Failed to call Events API: ${e.message}")
            }
        }
        return 1
    }

    // The API call runs off the server thread, so the reply goes back through it
    private fun tell(source: ServerCommandSource, message: String) {
        source.server.execute { source.sendFeedback({ Text.literal(message) }, true) }
    }
}
