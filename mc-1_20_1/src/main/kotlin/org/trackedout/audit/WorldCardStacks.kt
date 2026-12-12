package org.trackedout.audit

import net.minecraft.block.ChestBlock
import net.minecraft.block.entity.BlockEntity
import net.minecraft.block.enums.ChestType
import net.minecraft.block.entity.HopperBlockEntity
import net.minecraft.entity.EntityType
import net.minecraft.inventory.Inventory
import net.minecraft.item.ItemStack
import net.minecraft.registry.Registries
import net.minecraft.server.world.ServerWorld
import net.minecraft.util.math.BlockPos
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
            foundContainers(box, allContainers).flatMap { it.stacks }
        }

    /** Runs [action] on every container and hopper minecart of the box while the chunks of the box stay loaded. */
    fun <T> withAllContainers(box: BoxBounds, action: (List<FoundContainer>) -> T): T =
        worldBlocks.withForcedChunks(worldBlocks.chunksOf(box)) {
            action(foundContainers(box, allContainers = true))
        }

    /**
     * The container at [pos] with its stacks, and for a double chest the other half too. Empty when there is no
     * container there. Each half is its own block entity, so its stacks keep their own position and slots.
     */
    fun containersAt(pos: BlockPos): List<FoundContainer> =
        (listOf(pos) + listOfNotNull(otherHalfOfChest(pos))).mapNotNull(::containerAt)

    private fun containerAt(pos: BlockPos): FoundContainer? {
        val blockEntity = world.getBlockEntity(pos) ?: return null
        val inventory = blockEntity as? Inventory ?: return null
        return foundContainer(pos, containerId(blockEntity), inventory)
    }

    private fun otherHalfOfChest(pos: BlockPos): BlockPos? {
        val state = world.getBlockState(pos)
        if (state.block !is ChestBlock || state.get(ChestBlock.CHEST_TYPE) == ChestType.SINGLE) {
            return null
        }
        return pos.offset(ChestBlock.getFacing(state))
    }

    private fun containerId(blockEntity: BlockEntity) = Registries.BLOCK_ENTITY_TYPE.getId(blockEntity.type).toString()

    private fun foundContainers(box: BoxBounds, allContainers: Boolean): List<FoundContainer> =
        blockContainers(box, allContainers) + hopperMinecartContainers(box)

    private fun blockContainers(box: BoxBounds, allContainers: Boolean): List<FoundContainer> =
        worldBlocks.chunksOf(box).flatMap { chunkPos ->
            world.getChunk(chunkPos.x, chunkPos.z).blockEntities.values.toList()
                .filter { box.contains(it.pos.x, it.pos.y, it.pos.z) }
                .filter { if (allContainers) it is Inventory else it is HopperBlockEntity }
                .sortedWith(compareBy({ it.pos.x }, { it.pos.y }, { it.pos.z }))
                .map { blockEntity -> foundContainer(blockEntity.pos, containerId(blockEntity), blockEntity as Inventory) }
        }

    private fun hopperMinecartContainers(box: BoxBounds): List<FoundContainer> {
        val area = Box(
            box.minX.toDouble(), box.minY.toDouble(), box.minZ.toDouble(),
            box.maxX + 1.0, box.maxY + 1.0, box.maxZ + 1.0,
        )
        return world.getEntitiesByType(EntityType.HOPPER_MINECART, area) { true }.map { minecart ->
            foundContainer(minecart.blockPos, "minecraft:hopper_minecart", minecart)
        }
    }

    private fun foundContainer(pos: BlockPos, id: String, inventory: Inventory) =
        FoundContainer(pos, id, inventory, stacksOf(inventory, id, pos.x, pos.y, pos.z))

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

/** A container block found in the world, its inventory and the stacks in it. */
class FoundContainer(val pos: BlockPos, val id: String, val inventory: Inventory, val stacks: List<ScannedStack>)
