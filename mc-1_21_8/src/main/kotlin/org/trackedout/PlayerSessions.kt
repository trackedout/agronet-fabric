package org.trackedout

import net.fabricmc.fabric.api.networking.v1.PacketSender
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.network.ServerPlayNetworkHandler
import net.minecraft.util.Formatting
import org.slf4j.LoggerFactory
import org.trackedout.client.apis.ScoreApi
import org.trackedout.data.CatalogUnavailableException
import org.trackedout.data.LeagueRegistry
import org.trackedout.run.applyInitRunWithScores
import org.trackedout.run.PlayerScores
import org.trackedout.run.RunClaimLoader
import org.trackedout.run.runInitRunWithCommands
import org.trackedout.scoreblock.ScoreBlockRuntime

private const val MAX_SCORES = 10_000

/**
 * A player joins: their run is loaded from the claim and their scores from dunga-dunga are put on the scoreboard.
 * A player leaves: the server reports who is left and stores the player's tracked scores.
 */
class PlayerSessions(
    private val claimLoader: RunClaimLoader,
    private val scoreApi: ScoreApi,
    private val heartbeat: ServerHeartbeat,
) : ServerPlayConnectionEvents.Join, ServerPlayConnectionEvents.Disconnect {
    private val logger = LoggerFactory.getLogger("Agronet")

    override fun onPlayReady(handler: ServerPlayNetworkHandler, sender: PacketSender, server: MinecraftServer) {
        val player = handler.player
        val playerName = player.nameForScoreboard

        heartbeat.onPlayerJoined(server.playerManager.playerList.map { it.nameForScoreboard })

        try {
            val startedRun = !RunContext.initialized && claimLoader.load(playerName)

            if (RunContext.isRunPlayer(playerName)) {
                val league = RunContext.runLeague?.let { LeagueRegistry.getBySlug(it) }
                applyInitRunWithScores(league?.initRunWithScores, VanillaScoreboard(server.scoreboard))
                if (startedRun) {
                    runInitRunWithCommands(league?.initRunWithCommands, server::executeConsoleCommand)
                }
                loadScores(server, playerName)
            } else if (!RunContext.initialized) {
                player.sendMessage("No matching claim found for your run, contact a moderator (unless you are spectating)", Formatting.RED)
            }
        } catch (e: CatalogUnavailableException) {
            logger.error("Refusing to start the run for $playerName: ${e.message}", e)
            player.sendMessage("The data for your run could not be loaded, so your run cannot start. Contact a moderator", Formatting.RED)
        } catch (e: Exception) {
            logger.error("Failed to load the run of $playerName: ${e.message}", e)
            player.sendMessage(
                "A critical error occurred when attempting to fetch your data from dunga-dunga, and your data could not be imported. Contact a moderator",
                Formatting.RED,
            )
        }
    }

    override fun onPlayDisconnect(handler: ServerPlayNetworkHandler, server: MinecraftServer) {
        val playerName = handler.player.nameForScoreboard
        val stayingPlayers = server.playerManager.playerList.map { it.nameForScoreboard }.filter { it != playerName }

        // dunga-dunga shuts the server down when nobody is left
        heartbeat.sendServerOnline(stayingPlayers)
        ScoreBlockRuntime.scoreSync?.sync(playerName)
    }

    private fun loadScores(server: MinecraftServer, playerName: String) {
        val slug = RunContext.runLeague ?: return
        val startTime = System.currentTimeMillis()
        val results = scoreApi.scoresGet(player = playerName, slug = slug, limit = MAX_SCORES).results.orEmpty()
        PlayerScores(results).applyTo(VanillaScoreboard(server.scoreboard), playerName)
        logger.info("Loaded ${results.size} scores of $playerName from '$slug' in ${System.currentTimeMillis() - startTime}ms")
    }
}
