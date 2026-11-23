package org.trackedout.scoreblock

import net.minecraft.block.entity.BlockEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.math.BlockPos

/** Finds score blocks in the chunks that are loaded, without loading any */
object ScoreBlockScanner {
    private const val BLOCKS_PER_CHUNK_SHIFT = 4

    /** The score blocks within [radius] blocks of [center], nearest first */
    fun near(world: ServerWorld, center: BlockPos, radius: Int): List<ScoreBlockEntity> =
        allNear(world, center, radius).filterIsInstance<ScoreBlockEntity>()

    /** The block entities of any kind within [radius] blocks of [center], nearest first */
    fun allNear(world: ServerWorld, center: BlockPos, radius: Int): List<BlockEntity> {
        val chunkRadius = (radius shr BLOCKS_PER_CHUNK_SHIFT) + 1
        val centerChunkX = center.x shr BLOCKS_PER_CHUNK_SHIFT
        val centerChunkZ = center.z shr BLOCKS_PER_CHUNK_SHIFT
        val limit = radius.toDouble() * radius

        return (centerChunkX - chunkRadius..centerChunkX + chunkRadius)
            .flatMap { x -> (centerChunkZ - chunkRadius..centerChunkZ + chunkRadius).mapNotNull { z -> world.chunkManager.getWorldChunk(x, z) } }
            .flatMap { it.blockEntities.values }
            .filter { it.pos.getSquaredDistance(center) <= limit }
            .sortedBy { it.pos.getSquaredDistance(center) }
    }
}
