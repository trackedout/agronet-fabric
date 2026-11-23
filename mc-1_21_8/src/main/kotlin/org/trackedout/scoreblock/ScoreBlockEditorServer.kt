package org.trackedout.scoreblock

import me.lucko.fabric.api.permissions.v0.Permissions
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import org.trackedout.RunContext
import org.trackedout.isSandboxServer
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.net.OpenScoreBlockEditor
import org.trackedout.scoreblock.net.RequestScoreBlockEditor
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.ScoreBlockActivity
import org.trackedout.scoreblock.net.SetScoreBlockDebug
import org.trackedout.scoreblock.net.TestScoreBlock

private const val OPERATOR_PERMISSION_LEVEL = 2

/** Grants editing score blocks without being an operator */
const val EDIT_PERMISSION = "agronet.scoreblock.edit"
private const val MAX_EDIT_DISTANCE_BLOCKS = 8.0

/**
 * The server side of the score block editor, which the Agronet client mod shows. The client only says what it wants,
 * every request is checked here the same way as the /score-block command.
 */
object ScoreBlockEditorServer {
    fun register() {
        PayloadTypeRegistry.playS2C().register(OpenScoreBlockEditor.ID, OpenScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playS2C().register(ScoreBlockActivity.ID, ScoreBlockActivity.CODEC)
        PayloadTypeRegistry.playC2S().register(SetScoreBlockDebug.ID, SetScoreBlockDebug.CODEC)
        PayloadTypeRegistry.playC2S().register(RequestScoreBlockEditor.ID, RequestScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playC2S().register(SaveScoreRule.ID, SaveScoreRule.CODEC)
        PayloadTypeRegistry.playC2S().register(TestScoreBlock.ID, TestScoreBlock.CODEC)

        ServerPlayNetworking.registerGlobalReceiver(SetScoreBlockDebug.ID) { payload, context -> watch(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(RequestScoreBlockEditor.ID) { payload, context -> request(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(SaveScoreRule.ID) { payload, context -> save(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(TestScoreBlock.ID) { payload, context -> test(context.player(), payload) }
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
        tell(player, "Saved. ${rule.summary()}", Formatting.GREEN)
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
        if (player.squaredDistanceTo(pos.toCenterPos()) > MAX_EDIT_DISTANCE_BLOCKS * MAX_EDIT_DISTANCE_BLOCKS) {
            tell(player, "You are too far from that score block", Formatting.RED)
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
