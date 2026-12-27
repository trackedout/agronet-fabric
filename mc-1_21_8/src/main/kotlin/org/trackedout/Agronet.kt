package org.trackedout

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.CommandManager.argument
import net.minecraft.server.command.CommandManager.literal
import org.slf4j.LoggerFactory
import org.trackedout.commands.LogEventCommand
import org.trackedout.commands.ScoreBlockCommand
import org.trackedout.commands.SnapshotCommand
import org.trackedout.data.LeagueRegistry
import org.trackedout.run.ApiClaimStore
import org.trackedout.run.RunClaimLoader
import org.trackedout.run.ScorePublisher
import org.trackedout.scoreblock.ScoreBlockEditorServer
import org.trackedout.scoreblock.ScoreBlockRuntime
import org.trackedout.scoreblock.VanillaRuleOutputs
import org.trackedout.scoreblock.ScoreBlocks
import org.trackedout.tasks.ApiTaskStore
import org.trackedout.tasks.NOTHING_TO_PREPARE
import org.trackedout.tasks.TaskRunner
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val OPERATOR_PERMISSION_LEVEL = 2
private const val TASK_POLL_SECONDS = 3L

/**
 * Agronet for the leagues that are not Decked Out. A world of vanilla redstone reports its scores with score blocks
 * and its events with /log-event, and the server keeps dunga-dunga informed about itself and its players.
 */
object Agronet : ModInitializer {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val scheduler = Executors.newScheduledThreadPool(2)
    private val roster = PlayerRoster()

    override fun onInitialize() {
        val environment = AgronetEnvironment()
        val apis = ApiClients(environment.dungaApiPath)
        AgronetBootstrap(environment, apis).initialize()

        val eventsApi = EventsApiWithContext(apis.events, RunContext.serverName)
        val publisher = ScorePublisher { apis.scores.scoresPost(it) }
        val heartbeat = ServerHeartbeat({ eventsApi.eventsPost(it) }, PooledAsyncRunner, roster)

        ProxyMessage.register()
        ScoreBlocks.register()
        ScoreBlockEditorServer.register()
        val gameEvents = GameEventLog { eventsApi.eventsPost(it) }
        registerCommands(environment, apis, gameEvents)
        registerPlayerEvents(apis, heartbeat)
        registerServerEvents(apis, eventsApi, gameEvents, heartbeat, publisher)

        logger.info("Agronet for Minecraft 1.21.8 online (server ${RunContext.serverName})")
    }

    private fun registerCommands(environment: AgronetEnvironment, apis: ApiClients, gameEvents: GameEventLog) {
        val logEvent = LogEventCommand(gameEvents, PooledAsyncRunner, ::syncAllPlayers)
        val snapshot = SnapshotCommand(RunContext.serverName, environment.worldSlug ?: environment.leagueSlug.orEmpty())
        val scoreBlock = ScoreBlockCommand()

        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            dispatcher.register(
                literal("log-event")
                    .requires { it.hasPermissionLevel(OPERATOR_PERMISSION_LEVEL) }
                    .then(
                        argument("event", StringArgumentType.word())
                            .executes(logEvent::run)
                            .then(argument("count", IntegerArgumentType.integer(1)).executes(logEvent::run))
                    )
            )
            dispatcher.register(literal("create-snapshot").requires { it.hasPermissionLevel(OPERATOR_PERMISSION_LEVEL) }.executes(snapshot::run))
            dispatcher.register(scoreBlock.node())

            listOf("leave", "lobby").forEach { name ->
                dispatcher.register(
                    literal(name).executes { context ->
                        apis.tasks.sendPlayerToLobby(context.source.name)
                        context.source.player?.sendToLobby()
                        1
                    }
                )
            }
        }
    }

    private fun registerPlayerEvents(apis: ApiClients, heartbeat: ServerHeartbeat) {
        val sessions = PlayerSessions(RunClaimLoader(ApiClaimStore(apis.claims), RunContext.catalogStore, LeagueRegistry::refresh), apis.scores, heartbeat)
        ServerPlayConnectionEvents.JOIN.register(sessions)
        ServerPlayConnectionEvents.DISCONNECT.register(sessions)
    }

    private fun registerServerEvents(apis: ApiClients, eventsApi: EventsApiWithContext, gameEvents: GameEventLog, heartbeat: ServerHeartbeat, publisher: ScorePublisher) {
        ServerTickEvents.START_SERVER_TICK.register { server ->
            val names = server.playerManager.playerList.map { it.nameForScoreboard }
            roster.update(all = names, active = names)
        }

        ServerLifecycleEvents.SERVER_STARTED.register { server ->
            ScoreBlockRuntime.start(server, publisher, PooledAsyncRunner, VanillaRuleOutputs(server, gameEvents, ::syncAllPlayers))

            val taskRunner = TaskRunner(
                ApiTaskStore(apis.tasks),
                ApiClaimStore(apis.claims),
                { eventsApi.eventsPost(it) },
                FabricTaskHost(server),
                NOTHING_TO_PREPARE,
            )
            scheduler.scheduleAtFixedRate({
                try {
                    taskRunner.fetchAndExecuteTasks()
                } catch (e: Exception) {
                    logger.error("Failed to fetch tasks: ${e.message}", e)
                }
            }, 0, TASK_POLL_SECONDS, TimeUnit.SECONDS)

            heartbeat.start(scheduler)
        }

        ServerLifecycleEvents.SERVER_STOPPING.register {
            logger.warn("Server shutting down! Sending server-closing event")
            scheduler.shutdown()
            heartbeat.sendServerClosing()
        }
    }

    // The run is over: store what everyone has before they leave
    private fun syncAllPlayers(server: MinecraftServer) {
        server.execute { server.playerManager.playerList.forEach { ScoreBlockRuntime.scoreSync?.sync(it.nameForScoreboard) } }
    }
}
