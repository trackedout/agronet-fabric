package org.trackedout.audit

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import net.minecraft.inventory.Inventory
import org.trackedout.cards.CardCatalog
import org.trackedout.data.JsonToNbtConverter
import org.trackedout.rewrite.BoxBounds

/** A stack whose tag was replaced: the card, its slot, what differed and the tag it had, so it can be put back by hand. */
@Serializable
data class FixedStack(val card: String, val slot: Int, val differences: List<FieldDifference>, val oldTag: JsonObject?)

/**
 * Gives every card stack of a container that differs from the catalog the catalog's tag, as a card given to a player
 * has it. Only the tag changes, so the item and the count stay. Stacks in [skippedAreas] are left alone.
 */
class CardStackFixer(private val cards: CardCatalog, skippedAreas: List<BoxBounds> = emptyList()) {
    private val audit = CardItemAudit(cards, skippedAreas)

    fun fix(container: FoundContainer): FixedContainer {
        val fixed = fix(container.inventory, container.stacks)
        val pos = container.pos
        return FixedContainer(ContainerLocation(container.id, pos.x, pos.y, pos.z, fixed.map { it.slot }), fixed)
    }

    private fun fix(inventory: Inventory, stacks: List<ScannedStack>): List<FixedStack> {
        val stacksBySlot = stacks.associateBy { it.slot }
        val fixed = audit.audit(stacks).mismatches.map { mismatch ->
            val slot = mismatch.location.slot
            inventory.getStack(slot).nbt = JsonToNbtConverter.fromJson(cards.require(mismatch.card).tag.toString())
            FixedStack(mismatch.card, slot, mismatch.differences, stacksBySlot[slot]?.tag)
        }
        if (fixed.isNotEmpty()) {
            inventory.markDirty()
        }
        return fixed
    }
}

/** A container `card-audit fix` looked at, with the slots it changed. */
@Serializable
data class FixedContainer(val container: ContainerLocation, val fixed: List<FixedStack>)

/** What `card-audit fix` writes to its report file, with the old tag of every slot it changed. */
@Serializable
data class CardFixReport(
    val timestamp: String,
    val server: String,
    val player: String?,
    val league: String,
    val containers: List<FixedContainer>,
)
