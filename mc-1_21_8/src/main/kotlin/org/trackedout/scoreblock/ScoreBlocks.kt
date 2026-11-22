package org.trackedout.scoreblock

import eu.pb4.polymer.core.api.block.PolymerBlockUtils
import eu.pb4.polymer.core.api.item.PolymerBlockItem
import net.fabricmc.fabric.api.`object`.builder.v1.block.entity.FabricBlockEntityTypeBuilder
import net.minecraft.block.AbstractBlock
import net.minecraft.block.entity.BlockEntityType
import net.minecraft.component.DataComponentTypes
import net.minecraft.item.Item
import net.minecraft.item.Items
import net.minecraft.registry.Registries
import net.minecraft.registry.Registry
import net.minecraft.registry.RegistryKey
import net.minecraft.registry.RegistryKeys
import net.minecraft.text.Text
import net.minecraft.util.Identifier

/** The score block, its block entity and its item. [register] must run during mod initialization. */
object ScoreBlocks {
    private val id = Identifier.of("agronet", "score_block")

    // The hardness of the lodestone the block looks like, so that mining feels the same to the client
    private const val LODESTONE_STRENGTH = 3.5f

    val block: ScoreBlock by lazy {
        Registry.register(
            Registries.BLOCK, id,
            ScoreBlock(AbstractBlock.Settings.create().registryKey(RegistryKey.of(RegistryKeys.BLOCK, id)).strength(LODESTONE_STRENGTH)),
        )
    }

    val entityType: BlockEntityType<ScoreBlockEntity> by lazy {
        Registry.register(Registries.BLOCK_ENTITY_TYPE, id, FabricBlockEntityTypeBuilder.create(::ScoreBlockEntity, block).build())
    }

    val item: Item by lazy {
        val settings = Item.Settings()
            .registryKey(RegistryKey.of(RegistryKeys.ITEM, id))
            .useBlockPrefixedTranslationKey()
            .component(DataComponentTypes.ITEM_NAME, Text.literal("Score Block"))
        Registry.register(Registries.ITEM, id, PolymerBlockItem(block, settings, Items.LODESTONE))
    }

    fun register() {
        block
        PolymerBlockUtils.registerBlockEntity(entityType)
        item
    }
}
