package org.trackedout.listeners

import kotlinx.serialization.json.Json
import net.fabricmc.fabric.api.networking.v1.PacketSender
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener
import net.minecraft.resource.ResourceManager
import net.minecraft.server.MinecraftServer
import net.minecraft.server.network.ServerPlayNetworkHandler
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.util.Formatting
import net.minecraft.util.Identifier
import net.minecraft.world.GameRules
import org.slf4j.LoggerFactory
import org.trackedout.EventsApiWithContext
import org.trackedout.RunContext
import org.trackedout.ServerHeartbeat
import org.trackedout.RunContext.serverName
import org.trackedout.actions.AddDeckToPlayerInventoryAction
import org.trackedout.actions.ReturnDungeonItemsToDeckAction
import org.trackedout.client.apis.ScoreApi
import org.trackedout.run.AdvancementCriterion
import org.trackedout.run.applyInitRunWithScores
import org.trackedout.run.PlayerScores
import org.trackedout.run.RunClaimLoader
import org.trackedout.run.runInitRunWithCommands
import org.trackedout.scoreboard.ScoreSyncer
import org.trackedout.scoreboard.VanillaScoreboard
import org.trackedout.sendMessage
import org.trackedout.runType
import org.trackedout.data.CatalogUnavailableException
import org.trackedout.data.LeagueRegistry
import org.trackedout.fs.executeConsoleCommand

val json = Json { ignoreUnknownKeys = true }

private const val RUN_TYPE_OBJECTIVE = "do2.utility.runType"
private const val RUN_ACTIVE_OBJECTIVE = "do2.run.active"
private const val DUNGEON_HOLDER = "\$dungeon"
private val COOP_GIVE_MAP_FUNCTION = Identifier("do2", "scoreboard/triggers/triggered/coop/give_map")

class AgronetPlayerConnectionListener(
    private val scoreApi: ScoreApi,
    private val claimLoader: RunClaimLoader,
    private val eventsApi: EventsApiWithContext,
    private val heartbeat: ServerHeartbeat,
    private val addDeckToPlayerInventoryAction: AddDeckToPlayerInventoryAction,
    private val returnDungeonItemsToDeckAction: ReturnDungeonItemsToDeckAction,
    private val scoreSyncer: ScoreSyncer,
) : ServerPlayConnectionEvents.Join, ServerPlayConnectionEvents.Disconnect, SimpleSynchronousResourceReloadListener {
    private val logger = LoggerFactory.getLogger("ServerPlayConnectionJoin")

    override fun getFabricId(): Identifier {
        return Identifier("agronet", "scoreboard")
    }

    // Use data from Brilliance to determine which objectives to store, and Card limits
    override fun reload(resourceManager: ResourceManager) {
        scoreSyncer.reload(resourceManager)
    }

    override fun onPlayReady(handler: ServerPlayNetworkHandler, sender: PacketSender, server: MinecraftServer) {
        val playerName = handler.player.entityName
        if (playerName.equals("TangoCam", ignoreCase = true)) {
            return
        }

        val joinEventStartTime = System.currentTimeMillis()

        var givePlayerTheirShulker = false
        try {
            var startedRun = false
            if (!RunContext.initialized) {
                startedRun = claimLoader.load(playerName)
            } else {
                logger.info("Run context is already initialized, skipping claim lookup for ${playerName}'s join event")
            }

            if (RunContext.isRunPlayer(playerName)) {
                setRunTypeScore(server, playerName)
                val league = LeagueRegistry.getBySlug(RunContext.playerContext(playerName).runType())
                applyInitRunWithScores(league?.initRunWithScores, VanillaScoreboard(server.scoreboard))
                if (startedRun) {
                    runInitRunWithCommands(league?.initRunWithCommands, server::executeConsoleCommand)
                }
                givePlayerTheirShulker = RunContext.runHasCatalog() && RunContext.takeDeckHandout(playerName)
            } else if (!RunContext.initialized) {
                handler.player.sendMessage("No matching claim found for your run, contact a moderator (unless you are spectating)", Formatting.RED)
            }

            val slug = RunContext.playerContext(playerName).runType()

            logger.info("Loading scores for $playerName from namespace '$slug'")
            var startTime = System.currentTimeMillis()
            val scores = scoreApi.scoresGet(
                player = playerName,
                slug = slug,
                limit = 10000,
            )
            logger.info("Fetched ${scores.results?.size} scoreboards for $playerName in ${System.currentTimeMillis() - startTime}ms")

            val playerScores = PlayerScores(scores.results!!)
            logger.info("Applying scoreboards: ${playerScores.scoreboards.map { it.key to it.value }}")
            startTime = System.currentTimeMillis()
            playerScores.applyTo(VanillaScoreboard(server.scoreboard), playerName)
            logger.info("Finished processing ${playerScores.scoreboards.size} scoreboards for $playerName in ${System.currentTimeMillis() - startTime}ms")

            applyAdvancements(handler.player, playerScores.advancements)

        } catch (e: CatalogUnavailableException) {
            logger.error("Refusing to start the run for $playerName: ${e.message}", e)
            handler.player.sendMessage(
                "The card data for your run could not be loaded, so your run cannot start. Contact a moderator", Formatting.RED
            )
            return
        } catch (e: Exception) {
            e.printStackTrace()
            handler.player.sendMessage(
                "A critical error occurred when attempting to fetch your data from dunga-dunga, " +
                    "and your data could not be imported. Contact a moderator.", Formatting.RED
            )
        }

        if (givePlayerTheirShulker) {
            handler.player?.let { player ->
                server.commandSource?.let { commandSource ->
                    try {
                        addDeckToPlayerInventoryAction.execute(commandSource, player)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }

        if (RunContext.isCoopJoiner(playerName)) {
            giveCoopMap(server, handler.player)
        }

        logger.info("Finished handling join event for $playerName in ${System.currentTimeMillis() - joinEventStartTime}ms")
    }

    // Brilliance's give_map is what the co-op menu's MAP button runs. Late joiners are spectators, not co-op players
    private fun giveCoopMap(server: MinecraftServer, player: ServerPlayerEntity) {
        try {
            if (!isRunWaitingToStart(server)) {
                return
            }
            val manager = server.commandFunctionManager
            val function = manager.getFunction(COOP_GIVE_MAP_FUNCTION).orElse(null)
            if (function == null) {
                logger.warn("Function $COOP_GIVE_MAP_FUNCTION does not exist, not giving ${player.entityName} a co-op map")
                return
            }
            manager.execute(function, player.commandSource.withSilent().withMaxLevel(2))
            logger.info("Gave ${player.entityName} a co-op map")
        } catch (e: Exception) {
            logger.error("Failed to give ${player.entityName} a co-op map", e)
        }
    }

    private fun isRunWaitingToStart(server: MinecraftServer): Boolean {
        val objective = server.scoreboard.getNullableObjective(RUN_ACTIVE_OBJECTIVE) ?: return false
        return server.scoreboard.getPlayerScore(DUNGEON_HOLDER, objective).score == 0
    }

    private fun setRunTypeScore(server: MinecraftServer, playerName: String) {
        val runType = RunContext.playerContext(playerName).runType()
        val objective = server.scoreboard.getObjective(RUN_TYPE_OBJECTIVE)
        if (objective == null) {
            logger.info("No $RUN_TYPE_OBJECTIVE objective on this server, not setting the run type of $playerName")
            return
        }
        val playerScore = server.scoreboard.getPlayerScore(playerName, objective)
        playerScore.score = LeagueRegistry.getRunTypeIdForSlug(runType)
        logger.info("Set do2.utility.runType to ${playerScore.score} (${runType}) for $playerName")
    }

    private fun applyAdvancements(player: ServerPlayerEntity, criteria: List<AdvancementCriterion>) {
        val startTime = System.currentTimeMillis()
        val tracker = player.advancementTracker
        val server = player.server

        logger.info("Applying ${criteria.size} advancements for ${player.entityName}")
        server.gameRules.get(GameRules.ANNOUNCE_ADVANCEMENTS).set(false, server)

        criteria.forEach { criterion ->
            server.advancementLoader.advancements.find { it.id.namespace == criterion.namespace && it.id.path == criterion.path }?.let { advancement ->
                val obtained: Boolean? = tracker.getProgress(advancement).getCriterionProgress(criterion.criterion)?.isObtained
                if (obtained == null || !obtained) {
                    tracker.grantCriterion(advancement, criterion.criterion)
                }
            }
        }

        server.gameRules.get(GameRules.ANNOUNCE_ADVANCEMENTS).set(true, server)
        logger.info("Finished processing ${criteria.size} advancements for ${player.entityName} in ${System.currentTimeMillis() - startTime}ms")
    }

    override fun onPlayDisconnect(handler: ServerPlayNetworkHandler, server: MinecraftServer) {
        if (serverName.startsWith("builders", ignoreCase = true)) {
            return
        }

        val playerName = handler.player.entityName
        if (playerName.equals("TangoCam", ignoreCase = true)) {
            return
        }

        if (RunContext.gameWon) {
            returnDungeonItemsToDeckAction.execute(handler.player)
        }

        val playerListWithoutLeavingPlayer = server.playerManager.playerList
            .filter { player -> !player.commandTags.contains("do2.spectating") }
            .filter { player -> !player.entityName.equals(playerName, ignoreCase = true) }
            .map { player -> player.gameProfile.name }
            .toList()

        // We want dunga-dunga to shut down the server if no players are left after this player leaves
        heartbeat.sendServerOnline(playerListWithoutLeavingPlayer)

        scoreSyncer.syncPlayerScoreboard(server, handler.player)
    }
}
