package org.trackedout.scoreblock

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import org.trackedout.RunContext
import org.trackedout.isSandboxServer
import org.trackedout.scoreblock.net.OpenScoreBlockEditor
import org.trackedout.scoreblock.net.SaveScoreRule
import org.trackedout.scoreblock.net.TestScoreBlock

private const val OPERATOR_PERMISSION_LEVEL = 2
private const val MAX_EDIT_DISTANCE_BLOCKS = 8.0

/**
 * The server side of the score block editor, which the Agronet client mod shows. The client only says what it wants,
 * every request is checked here the same way as the /score-block command.
 */
object ScoreBlockEditorServer {
    fun register() {
        PayloadTypeRegistry.playS2C().register(OpenScoreBlockEditor.ID, OpenScoreBlockEditor.CODEC)
        PayloadTypeRegistry.playC2S().register(SaveScoreRule.ID, SaveScoreRule.CODEC)
        PayloadTypeRegistry.playC2S().register(TestScoreBlock.ID, TestScoreBlock.CODEC)

        ServerPlayNetworking.registerGlobalReceiver(SaveScoreRule.ID) { payload, context -> save(context.player(), payload) }
        ServerPlayNetworking.registerGlobalReceiver(TestScoreBlock.ID) { payload, context -> test(context.player(), payload) }
    }

    fun canEdit(source: ServerCommandSource): Boolean =
        isSandboxServer(RunContext.serverName) || source.hasPermissionLevel(OPERATOR_PERMISSION_LEVEL)

    fun hasEditor(player: ServerPlayerEntity): Boolean = ServerPlayNetworking.canSend(player, OpenScoreBlockEditor.ID)

    fun open(player: ServerPlayerEntity, pos: BlockPos, entity: ScoreBlockEntity) {
        ServerPlayNetworking.send(player, OpenScoreBlockEditor(pos, entity.rule?.toJson().orEmpty()))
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
        if (entity.fire(player.world, ignoreCooldown = true)) {
            tell(player, "Fired the block", Formatting.GREEN)
        } else {
            tell(player, "The block has no rule yet, or the server has not finished starting", Formatting.RED)
        }
    }

    private fun editableBlock(player: ServerPlayerEntity, pos: BlockPos): ScoreBlockEntity? {
        if (!canEdit(player.commandSource)) {
            return null
        }
        if (player.squaredDistanceTo(pos.toCenterPos()) > MAX_EDIT_DISTANCE_BLOCKS * MAX_EDIT_DISTANCE_BLOCKS) {
            tell(player, "You are too far from that score block", Formatting.RED)
            return null
        }
        return player.world.getBlockEntity(pos) as? ScoreBlockEntity
    }

    private fun tell(player: ServerPlayerEntity, message: String, format: Formatting) {
        player.sendMessage(Text.literal(message).formatted(format), false)
    }
}
