package org.trackedout.audit

import net.minecraft.block.entity.HopperBlockEntity
import net.minecraft.entity.EntityType
import net.minecraft.inventory.Inventory
import net.minecraft.item.ItemStack
import net.minecraft.registry.Registries
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.math.Box
import org.trackedout.rewrite.BoxBounds
import org.trackedout.rewrite.WorldBlocks

/** Reads the item stacks of the containers in a [ServerWorld], force-loading the chunks of the box while it does. */
class WorldCardStacks(private val world: ServerWorld) {
    private val worldBlocks = WorldBlocks(world)

    val dimension: String
        get() = worldBlocks.dimension

    fun scan(box: BoxBounds, allContainers: Boolean): List<ScannedStack> =
        worldBlocks.withForcedChunks(worldBlocks.chunksOf(box)) {
            blockStacks(box, allContainers) + hopperMinecartStacks(box)
        }

    private fun blockStacks(box: BoxBounds, allContainers: Boolean): List<ScannedStack> =
        worldBlocks.chunksOf(box).flatMap { chunkPos ->
            world.getChunk(chunkPos.x, chunkPos.z).blockEntities.values.toList()
                .filter { box.contains(it.pos.x, it.pos.y, it.pos.z) }
                .filter { if (allContainers) it is Inventory else it is HopperBlockEntity }
                .sortedWith(compareBy({ it.pos.x }, { it.pos.y }, { it.pos.z }))
                .flatMap { blockEntity ->
                    val container = Registries.BLOCK_ENTITY_TYPE.getId(blockEntity.type).toString()
                    stacksOf(blockEntity as Inventory, container, blockEntity.pos.x, blockEntity.pos.y, blockEntity.pos.z)
                }
        }

    private fun hopperMinecartStacks(box: BoxBounds): List<ScannedStack> {
        val area = Box(
            box.minX.toDouble(), box.minY.toDouble(), box.minZ.toDouble(),
            box.maxX + 1.0, box.maxY + 1.0, box.maxZ + 1.0,
        )
        return world.getEntitiesByType(EntityType.HOPPER_MINECART, area) { true }.flatMap { minecart ->
            stacksOf(minecart, "minecraft:hopper_minecart", minecart.blockX, minecart.blockY, minecart.blockZ)
        }
    }

    private fun stacksOf(inventory: Inventory, container: String, x: Int, y: Int, z: Int): List<ScannedStack> =
        (0 until inventory.size())
            .map { slot -> slot to inventory.getStack(slot) }
            .filter { (_, stack) -> !stack.isEmpty }
            .map { (slot, stack) -> scannedStack(stack, container, x, y, z, slot) }

    private fun scannedStack(stack: ItemStack, container: String, x: Int, y: Int, z: Int, slot: Int) =
        ScannedStack(
            container = container,
            x = x,
            y = y,
            z = z,
            slot = slot,
            itemId = Registries.ITEM.getId(stack.item).toString(),
            tag = stack.nbt?.let(NbtJson::toJson),
        )
}
