package org.trackedout.commands

import com.mojang.brigadier.context.CommandContext
import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.PooledAsyncRunner
import org.trackedout.fs.enforceEditGamerules
import org.trackedout.snapshot.SnapshotOutput
import org.trackedout.snapshot.SnapshotService
import org.trackedout.snapshot.Tone
import org.trackedout.snapshot.WorldSaver
import java.util.concurrent.TimeUnit

private const val SAVE_POLL_INTERVAL_MS = 100L
private const val SAVE_WAIT_TIMEOUT_MS = 30_000
private const val SAVE_TIMEOUT_SECONDS = 60L

/** `/create-snapshot`, see [SnapshotService] */
class SnapshotCommand(
    serverName: String,
    worldSlug: String,
) : PlayerCommand {
    private val snapshots = SnapshotService(serverName, worldSlug, PooledAsyncRunner)

    override fun run(context: CommandContext<ServerCommandSource>): Int {
        val source = context.source
        val server = source.server

        val started = snapshots.create(ServerWorldSaver(server), SourceOutput(source))
        if (started) {
            // The datapack may have disabled command feedback; make sure the player can see this command's own output
            server.execute { server.enforceEditGamerules() }
        }
        return if (started) 1 else 0
    }

    private class SourceOutput(private val source: ServerCommandSource) : SnapshotOutput {
        override fun tell(tone: Tone, message: String) {
            val formatting = when (tone) {
                Tone.PROGRESS -> Formatting.YELLOW
                Tone.SUCCESS -> Formatting.GREEN
                Tone.ERROR -> Formatting.RED
                Tone.QUIET -> Formatting.GRAY
            }
            val broadcastToOps = tone == Tone.PROGRESS || tone == Tone.SUCCESS
            source.sendFeedback({ Text.literal(message).formatted(formatting) }, broadcastToOps)
        }
    }

    /**
     * A native, race-safe save: waits for any save in flight, then flushes a full save and the player data on the
     * server thread, so the files on disk are consistent when restic reads them.
     */
    private class ServerWorldSaver(private val server: MinecraftServer) : WorldSaver {
        override fun saveToDisk() {
            var waited = 0
            while (server.isSaving && waited < SAVE_WAIT_TIMEOUT_MS) {
                Thread.sleep(SAVE_POLL_INTERVAL_MS)
                waited += SAVE_POLL_INTERVAL_MS.toInt()
            }

            // force=true saves every world even if saving is disabled; flush=true blocks until all chunks are written
            server.submit<Boolean> {
                val saved = server.saveAll(/* suppressLogs = */ true, /* flush = */ true, /* force = */ true)
                server.playerManager.saveAllPlayerData()
                saved
            }.get(SAVE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }
}
