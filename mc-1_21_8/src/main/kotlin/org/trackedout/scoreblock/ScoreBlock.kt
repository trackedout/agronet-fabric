package org.trackedout.scoreblock

import com.mojang.serialization.MapCodec
import eu.pb4.polymer.core.api.block.PolymerBlock
import net.minecraft.block.AbstractBlock
import net.minecraft.block.Block
import net.minecraft.block.BlockState
import net.minecraft.block.BlockWithEntity
import net.minecraft.block.Blocks
import net.minecraft.block.entity.BlockEntity
import net.minecraft.entity.player.PlayerEntity
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.state.StateManager
import net.minecraft.state.property.Properties
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.ActionResult
import net.minecraft.util.hit.BlockHitResult
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.random.Random
import net.minecraft.world.World
import net.minecraft.world.block.WireOrientation
import xyz.nucleoid.packettweaker.PacketContext

/**
 * Changes a scoreboard value when it gets a redstone signal, so that a world made of vanilla redstone can report
 * scores without a datapack. Players without the mod see a lodestone.
 */
class ScoreBlock(settings: Settings) : BlockWithEntity(settings), PolymerBlock {
    init {
        defaultState = stateManager.defaultState.with(POWERED, false)
    }

    override fun getCodec(): MapCodec<out BlockWithEntity> = CODEC

    override fun createBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = ScoreBlockEntity(pos, state)

    override fun appendProperties(builder: StateManager.Builder<Block, BlockState>) {
        builder.add(POWERED)
    }

    override fun getPolymerBlockState(state: BlockState, context: PacketContext): BlockState = Blocks.LODESTONE.defaultState

    // Opens the editor for the people who edit, so they do not have to type a command. Sneaking keeps the normal
    // interaction, such as placing a block against it.
    override fun onUse(state: BlockState, world: World, pos: BlockPos, player: PlayerEntity, hit: BlockHitResult): ActionResult {
        val editor = player as? ServerPlayerEntity
        if (world !is ServerWorld || editor == null || editor.isSneaking) {
            return ActionResult.PASS
        }
        return if (ScoreBlockEditorServer.openEditorFor(editor, pos)) ActionResult.SUCCESS else ActionResult.PASS
    }

    // The block fires when the signal arrives, not for as long as it lasts
    override fun neighborUpdate(
        state: BlockState,
        world: World,
        pos: BlockPos,
        sourceBlock: Block,
        wireOrientation: WireOrientation?,
        notify: Boolean,
    ) {
        if (world !is ServerWorld) {
            return
        }
        val powered = world.isReceivingRedstonePower(pos)
        if (powered == state.get(POWERED)) {
            return
        }

        world.setBlockState(pos, state.with(POWERED, powered), NOTIFY_LISTENERS)
        ScoreBlockDebug.signal(world, pos, powered)
        (world.getBlockEntity(pos) as? ScoreBlockEntity)?.onSignal(world, powered)
    }

    // The checks that the entity asked for, for a minimum pulse or a trigger that repeats
    override fun scheduledTick(state: BlockState, world: ServerWorld, pos: BlockPos, random: Random) {
        (world.getBlockEntity(pos) as? ScoreBlockEntity)?.onCheck(world, state.get(POWERED))
    }

    companion object {
        val CODEC: MapCodec<ScoreBlock> = AbstractBlock.createCodec(::ScoreBlock)
        val POWERED = Properties.POWERED
    }
}
