package org.trackedout.scoreblock

import com.mojang.serialization.MapCodec
import eu.pb4.polymer.core.api.block.PolymerBlock
import net.minecraft.block.AbstractBlock
import net.minecraft.block.Block
import net.minecraft.block.BlockState
import net.minecraft.block.BlockWithEntity
import net.minecraft.block.Blocks
import net.minecraft.block.entity.BlockEntity
import net.minecraft.state.StateManager
import net.minecraft.state.property.Properties
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.math.BlockPos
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
        if (powered) {
            (world.getBlockEntity(pos) as? ScoreBlockEntity)?.fire(world)
        }
    }

    companion object {
        val CODEC: MapCodec<ScoreBlock> = AbstractBlock.createCodec(::ScoreBlock)
        val POWERED = Properties.POWERED
    }
}
