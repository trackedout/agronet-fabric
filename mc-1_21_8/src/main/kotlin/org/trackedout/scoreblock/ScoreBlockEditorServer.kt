package org.trackedout.scoreblock

import me.lucko.fabric.api.permissions.v0.Permissions
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.trackedout.RunContext
import org.trackedout.isSandboxServer
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.net.KnownObjectives
import org.trackedout.scoreblock.net.ListedScoreBlock
import org.trackedout.scoreblock.net.RequestKnownObjectives
import org.trackedout.scoreblock.net.OpenScoreBlockEditor
import org.trackedout.scoreblock.net.RequestScoreBlockList
import org.trackedout.scoreblock.net.ScoreBlockList
import org.trackedout.scoreblock.net.OverviewEntry
import org.trackedout.scoreblock.net.ScoreBlockOverview
import org.trackedout.scoreblock.net.SetScoreBlockOverview
import org.trackedout.scoreblock.net.RequestScoreBlockEditor
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.ScoreBlockActivity
import org.trackedout.scoreblock.net.SetScoreBlockDebug
import org.trackedout.scoreblock.net.TestScoreBlock

private const val OPERATOR_PERMISSION_LEVEL = 2

/** Grants editing score blocks without being an operator */
const val EDIT_PERMISSION = "agronet.scoreblock.edit"

private const val OVERVIEW_INTERVAL_TICKS = 10
private const val OVERVIEW_RADIUS_BLOCKS = 48
private const val OVERVIEW_MAX_ENTRIES = 200
private const val LIST_RADIUS_BLOCKS = 1024
private const val LIST_MAX_ENTRIES = 2000

/**
 * The server side of the score block editor, which the Agronet client mod shows. The client only says what it wants,
 * every request is checked here the same way as the /score-block command.
 */
object ScoreBlockEditorServer {
    fun register() {
        PayloadTypeRegistry.playS2C().register(OpenScoreBlockEditor.ID, OpenScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockActivity.ID, ScoreBlockActivity.CODEC)
        PayloadTypeRegistry.playC2S().register(SetScoreBlockDebug.ID, SetScoreBlockDebug.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockOverview.ID, ScoreBlockOverview.CODEC)
        PayloadTypeRegistry.playC2S().register(SetScoreBlockOverview.ID, SetScoreBlockOverview.CODEC)
        ServerPlayNetworking.registerGlobalReceiver(SetScoreBlockOverview.ID) { payload, context -> watchOverview(context.player(), payload) }
        ServerTickEvents.END_SERVER_TICK.register(::sendOverviews)
        PayloadTypeRegistry.playC2S().register(RequestScoreBlockEditor.ID, RequestScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playC2S().register(SaveScoreRule.ID, SaveScoreRule.CODEC)
        PayloadTypeRegistry.playC2S().register(TestScoreBlock.ID, TestScoreBlock.CODEC)
        PayloadTypeRegistry.playC2S().register(RequestScoreBlockList.ID, RequestScoreBlockList.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockList.ID, ScoreBlockList.CODEC)
        PayloadTypeRegistry.playC2S().register(RequestKnownObjectives.ID, RequestKnownObjectives.CODEC)
        PayloadTypeRegistry.playS2C().register(KnownObjectives.ID, KnownObjectives.CODEC)

        ServerPlayNetworking.registerGlobalReceiver(SetScoreBlockDebug.ID) { payload, context -> watch(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(RequestScoreBlockEditor.ID) { payload, context -> request(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(SaveScoreRule.ID) { payload, context -> save(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(TestScoreBlock.ID) { payload, context -> test(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(RequestScoreBlockList.ID) { _, context -> sendList(context.player()) }
        ServerPlayNetworking.registerGlobalReceiver(RequestKnownObjectives.ID) { _, context -> sendKnownObjectives(context.player()) }
    }

    fun canEdit(source: ServerCommandSource): Boolean =
        isSandboxServer(RunContext.serverName) || Permissions.check(source, EDIT_PERMISSION, OPERATOR_PERMISSION_LEVEL)

    fun hasEditor(player: ServerPlayerEntity): Boolean = ServerPlayNetworking.canSend(player, OpenScoreBlockEditor.ID)

    /** Opens the editor for the score block at [pos]. Returns false when the player cannot edit it or has no editor. */
    fun openEditorFor(player: ServerPlayerEntity, pos: BlockPos): Boolean {
        val entity = player.world.getBlockEntity(pos) as? ScoreBlockEntity ?: return false
        if (!canEdit(player.commandSource) || !hasEditor(player)) {
            return false
        }
        ServerPlayNetworking.send(player, OpenScoreBlockEditor(pos, entity.rule?.toJson().orEmpty()))
        return true
    }

    private val overviewWatchers: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    private fun watchOverview(player: ServerPlayerEntity, payload: SetScoreBlockOverview) {
        if (payload.enabled && canEdit(player.commandSource)) overviewWatchers.add(player.uuid) else overviewWatchers.remove(player.uuid)
    }

    private fun sendOverviews(server: MinecraftServer) {
        if (overviewWatchers.isEmpty() || server.ticks % OVERVIEW_INTERVAL_TICKS != 0) {
            return
        }
        server.playerManager.playerList.filter { it.uuid in overviewWatchers }.forEach { player ->
            val entries = ScoreBlockScanner.near(player.world as ServerWorld, player.blockPos, OVERVIEW_RADIUS_BLOCKS)
                .take(OVERVIEW_MAX_ENTRIES)
                .map { OverviewEntry(it.pos.toImmutable(), it.isPowered(), it.status()) }
            ServerPlayNetworking.send(player, ScoreBlockOverview(entries))
        }
    }

    private fun sendList(player: ServerPlayerEntity) {
        if (!canEdit(player.commandSource)) {
            tell(player, "You may not edit score blocks", Formatting.RED)
            return
        }
        val found = ScoreBlockScanner.near(player.world as ServerWorld, player.blockPos, LIST_RADIUS_BLOCKS)
        val listed = found.take(LIST_MAX_ENTRIES).map(::listed)
        ServerPlayNetworking.send(player, ScoreBlockList(listed, truncated = found.size > LIST_MAX_ENTRIES))
    }

    private fun sendKnownObjectives(player: ServerPlayerEntity) {
        if (!canEdit(player.commandSource)) {
            return
        }
        val world = player.world as ServerWorld
        val inScoreBlocks = ScoreBlockScanner.near(world, player.blockPos, LIST_RADIUS_BLOCKS)
            .flatMap { entity -> entity.rule?.resolvedEffects().orEmpty().map { it.objective } }
        val inScoreboard = world.server.scoreboard.objectives.map { it.name }
        val tracked = ScoreBlockRuntime.tracked?.all().orEmpty()
        ServerPlayNetworking.send(player, KnownObjectives(sorted(inScoreBlocks), sorted(inScoreboard), sorted(tracked)))
    }

    private fun sorted(names: Collection<String>): List<String> = names.filter { it.isNotBlank() }.distinct().sorted()

    private fun listed(entity: ScoreBlockEntity): ListedScoreBlock {
        val effects = entity.rule?.resolvedEffects().orEmpty()
        return ListedScoreBlock(
            entity.pos.toImmutable(),
            entity.rule?.displayName().orEmpty(),
            entity.isPowered(),
            entity.status(),
            effects.map { it.objective }.distinct(),
            effects.map { it.operation.jsonName }.distinct(),
            if (entity.rule == null) "No rule" else effects.joinToString("; ") { it.summary() },
        )
    }

    private fun watch(player: ServerPlayerEntity, payload: SetScoreBlockDebug) {
        if (canEdit(player.commandSource)) {
            ScoreBlockDebug.watch(player, payload.enabled)
        }
    }

    private fun request(player: ServerPlayerEntity, payload: RequestScoreBlockEditor) {
        if (editableBlock(player, payload.pos) != null) {
            openEditorFor(player, payload.pos)
        }
    }

    private fun save(player: ServerPlayerEntity, payload: SaveScoreRule) {
        val entity = editableBlock(player, payload.pos) ?: return
        val rule = ScoreRule.fromJson(payload.ruleJson)
        val problem = if (rule == null) "That is not a score rule" else rule.problem()
        if (rule == null || problem != null) {
            tell(player, "Not saved: $problem", Formatting.RED)
            return
        }
        entity.configure(rule)
        tell(player, "Saved", Formatting.GREEN)
    }

    private fun test(player: ServerPlayerEntity, payload: TestScoreBlock) {
        val entity = editableBlock(player, payload.pos) ?: return
        val report = entity.fire(player.world, asTest = true)
        tell(player, if (report.fired) "Fired the block" else "Did not fire: ${report.message}", if (report.fired) Formatting.GREEN else Formatting.RED)
    }

    private fun editableBlock(player: ServerPlayerEntity, pos: BlockPos): ScoreBlockEntity? {
        if (!canEdit(player.commandSource)) {
            return null
        }
        if (!player.world.isChunkLoaded(pos)) {
            tell(player, "That score block is not in a loaded chunk", Formatting.RED)
            return null
        }
        val entity = player.world.getBlockEntity(pos) as? ScoreBlockEntity
        if (entity == null) {
            tell(player, "That is not a score block", Formatting.RED)
        }
        return entity
    }

    private fun tell(player: ServerPlayerEntity, message: String, format: Formatting) {
        player.sendMessage(Text.literal(message).formatted(format), false)
    }
}
