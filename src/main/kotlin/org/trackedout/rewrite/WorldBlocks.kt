package org.trackedout.rewrite

import net.minecraft.block.Block
import net.minecraft.block.Blocks
import net.minecraft.block.CommandBlock
import net.minecraft.block.entity.CommandBlockBlockEntity
import net.minecraft.entity.EntityType
import net.minecraft.entity.vehicle.CommandBlockMinecartEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Box
import net.minecraft.util.math.ChunkPos
import java.util.UUID

class ScanResult(val blocks: List<BlockInfo>, val sinks: List<CommandSink>)

/** Finds command blocks (and optionally command block minecarts) in a [ServerWorld]. */
class WorldBlocks(private val world: ServerWorld) {
    val dimension: String
        get() = world.registryKey.value.toString()

    fun scan(box: BoxBounds, includeMinecarts: Boolean): ScanResult {
        val blocks = mutableListOf<BlockInfo>()
        val sinks = mutableListOf<CommandSink>()

        withForcedChunks(chunksOf(box)) {
            scanBlocks(box, blocks, sinks)
            if (includeMinecarts) {
                scanMinecarts(box, blocks, sinks)
            }
        }
        return ScanResult(blocks, sinks)
    }

    /** The current command at a block position or of a minecart, or null if there is none. */
    fun currentCommand(entry: ReportEntry): String? = commandSink(entry)?.first

    fun commandSink(entry: ReportEntry): Pair<String, CommandSink>? {
        if (entry.entityUuid != null) {
            val minecart = world.getEntity(UUID.fromString(entry.entityUuid)) as? CommandBlockMinecartEntity ?: return null
            return minecart.commandExecutor.command to minecartSink(minecart)
        }
        val pos = BlockPos(entry.x, entry.y, entry.z)
        val blockEntity = world.getBlockEntity(pos) as? CommandBlockBlockEntity ?: return null
        return blockEntity.commandExecutor.command to blockSink(blockEntity)
    }

    /** Force-loads the chunks around the given positions while [action] runs, then releases them. */
    fun <T> withForcedChunks(chunks: Collection<ChunkPos>, action: () -> T): T {
        // Only release chunks this pass forced, so chunks already forced by an operator stay forced
        val newlyForced = chunks.filter { world.setChunkForced(it.x, it.z, true) }
        try {
            return action()
        } finally {
            newlyForced.forEach { world.setChunkForced(it.x, it.z, false) }
        }
    }

    fun chunksOf(box: BoxBounds): List<ChunkPos> =
        ((box.minX shr 4)..(box.maxX shr 4)).flatMap { cx -> ((box.minZ shr 4)..(box.maxZ shr 4)).map { cz -> ChunkPos(cx, cz) } }

    fun chunksOf(positions: Collection<BlockPos>): List<ChunkPos> = positions.map { ChunkPos(it) }.distinct()

    private fun scanBlocks(box: BoxBounds, blocks: MutableList<BlockInfo>, sinks: MutableList<CommandSink>) {
        chunksOf(box).forEach { chunkPos ->
            val chunk = world.getChunk(chunkPos.x, chunkPos.z)
            chunk.blockEntities.values.toList()
                .filterIsInstance<CommandBlockBlockEntity>()
                .filter { box.contains(it.pos.x, it.pos.y, it.pos.z) }
                .sortedWith(compareBy({ it.pos.x }, { it.pos.y }, { it.pos.z }))
                .forEach { blockEntity ->
                    blocks += describe(blockEntity)
                    sinks += blockSink(blockEntity)
                }
        }
    }

    private fun scanMinecarts(box: BoxBounds, blocks: MutableList<BlockInfo>, sinks: MutableList<CommandSink>) {
        val area = Box(box.minX.toDouble(), box.minY.toDouble(), box.minZ.toDouble(), box.maxX + 1.0, box.maxY + 1.0, box.maxZ + 1.0)
        world.getEntitiesByType(EntityType.COMMAND_BLOCK_MINECART, area) { true }.forEach { minecart ->
            blocks += BlockInfo(
                dimension = dimension,
                x = minecart.blockX, y = minecart.blockY, z = minecart.blockZ,
                blockType = "command_block_minecart",
                conditional = false, auto = false, chain = ChainPosition.NONE,
                command = minecart.commandExecutor.command,
                entityUuid = minecart.uuidAsString,
            )
            sinks += minecartSink(minecart)
        }
    }

    private fun describe(blockEntity: CommandBlockBlockEntity): BlockInfo {
        val pos = blockEntity.pos
        val state = world.getBlockState(pos)
        return BlockInfo(
            dimension = dimension,
            x = pos.x, y = pos.y, z = pos.z,
            blockType = state.block.translationKey.removePrefix("block.minecraft."),
            conditional = state.get(CommandBlock.CONDITIONAL),
            auto = blockEntity.isAuto,
            chain = chainPosition(pos),
            command = blockEntity.commandExecutor.command,
        )
    }

    private fun chainPosition(pos: BlockPos): ChainPosition {
        val state = world.getBlockState(pos)
        return when {
            state.isOf(Blocks.CHAIN_COMMAND_BLOCK) -> ChainPosition.MEMBER
            world.getBlockState(pos.offset(state.get(CommandBlock.FACING))).isOf(Blocks.CHAIN_COMMAND_BLOCK) -> ChainPosition.HEAD
            else -> ChainPosition.NONE
        }
    }

    private fun blockSink(blockEntity: CommandBlockBlockEntity) = object : CommandSink {
        override fun write(command: String) {
            blockEntity.commandExecutor.setCommand(command)
            blockEntity.markDirty()
            val state = world.getBlockState(blockEntity.pos)
            world.updateListeners(blockEntity.pos, state, state, Block.NOTIFY_LISTENERS)
        }
    }

    private fun minecartSink(minecart: CommandBlockMinecartEntity) = object : CommandSink {
        override fun write(command: String) {
            minecart.commandExecutor.setCommand(command)
        }
    }
}
