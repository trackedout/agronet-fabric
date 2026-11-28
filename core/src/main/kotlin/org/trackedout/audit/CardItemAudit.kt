package org.trackedout.audit

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.trackedout.cards.CardCatalog
import org.trackedout.cards.CatalogCard
import org.trackedout.rewrite.BoxBounds
import org.trackedout.rewrite.ReportBox

private const val MODEL_DATA = "CustomModelData"

/** An item stack found in a container of the world. [tag] is the stack's NBT as JSON, null when it has none. */
data class ScannedStack(
    val container: String,
    val x: Int,
    val y: Int,
    val z: Int,
    val slot: Int,
    val itemId: String,
    val tag: JsonObject?,
) {
    val location: StackLocation
        get() = StackLocation(container, x, y, z, slot)

    val modelData: Long?
        get() = (tag?.get(MODEL_DATA) as? JsonPrimitive)?.longOrNull
}

@Serializable
data class StackLocation(val container: String, val x: Int, val y: Int, val z: Int, val slot: Int)

/** A stack with the model data of [card] whose tag differs from the card's tag in the catalog. */
@Serializable
data class CardMismatch(val card: String, val location: StackLocation, val differences: List<FieldDifference>)

/** A stack named like [card] that has other model data, so the datapack does not treat it as that card. */
@Serializable
data class WrongModelData(val card: String, val location: StackLocation, val modelData: Long?)

@Serializable
data class CardAuditResult(
    val scannedStacks: Int,
    // Stacks in the skipped areas, which are not part of any other count
    val skippedStacks: Int,
    val cardStacks: Int,
    val cardsWithoutStack: List<String>,
    val mismatches: List<CardMismatch>,
    val namedLikeCardWithWrongModelData: List<WrongModelData>,
    // Stacks of a card item with model data that no card has, counted per "<item>:<model data>"
    val unknownModelData: Map<String, Int>,
) {
    val mismatchedCards: List<String>
        get() = mismatches.map { it.card }.distinct().sorted()

    val clean: Boolean
        get() = cardsWithoutStack.isEmpty() && mismatches.isEmpty() && namedLikeCardWithWrongModelData.isEmpty()
}

/**
 * Checks the item stacks of a world against the cards of a catalog. A stack is a card when it has the item
 * and the `CustomModelData` of a catalog card, which is how the datapack tells cards apart. Its tag must then
 * equal the card's tag, otherwise a hopper, dropper or deck check in the game does not recognise it.
 */
class CardItemAudit(private val cards: CardCatalog, private val skippedAreas: List<BoxBounds> = emptyList()) {
    private val cardsByModel: Map<ModelKey, CatalogCard> = indexByModel(cards)
    private val cardsByName: Map<String, CatalogCard> = cardsByModel.values.associateBy { it.name.trim() }
    private val cardItems: Set<String> = cardsByModel.keys.map { it.itemId }.toSet()

    fun audit(scanned: List<ScannedStack>): CardAuditResult {
        val (skipped, stacks) = scanned.partition(::isInSkippedArea)
        val cardStacks = stacks.mapNotNull { stack -> cardOf(stack)?.let { card -> card to stack } }
        val otherStacks = stacks.filter { cardOf(it) == null }

        return CardAuditResult(
            scannedStacks = stacks.size,
            skippedStacks = skipped.size,
            cardStacks = cardStacks.size,
            cardsWithoutStack = cards.slugs.minus(cardStacks.map { it.first.slug }.toSet()).sorted(),
            mismatches = cardStacks.mapNotNull { (card, stack) -> mismatchOf(card, stack) },
            namedLikeCardWithWrongModelData = otherStacks.mapNotNull(::wrongModelDataOf),
            unknownModelData = unknownModelData(otherStacks),
        )
    }

    private fun isInSkippedArea(stack: ScannedStack) = skippedAreas.any { it.contains(stack.x, stack.y, stack.z) }

    private fun cardOf(stack: ScannedStack): CatalogCard? =
        stack.modelData?.let { cardsByModel[ModelKey(stack.itemId, it)] }

    private fun mismatchOf(card: CatalogCard, stack: ScannedStack): CardMismatch? =
        TagComparison.differences(card.tag, stack.tag)
            .takeIf { it.isNotEmpty() }
            ?.let { CardMismatch(card.slug, stack.location, it) }

    private fun wrongModelDataOf(stack: ScannedStack): WrongModelData? =
        nameOf(stack)?.let(cardsByName::get)?.let { WrongModelData(it.slug, stack.location, stack.modelData) }

    private fun unknownModelData(stacks: List<ScannedStack>): Map<String, Int> =
        stacks.filter { it.modelData != null && it.itemId in cardItems }
            .groupingBy { "${it.itemId}:${it.modelData}" }
            .eachCount()
            .toSortedMap()

    // The item name is stored as a JSON text component
    private fun nameOf(stack: ScannedStack): String? {
        val display = stack.tag?.get("display") as? JsonObject
        val component = (display?.get("Name") as? JsonPrimitive)?.contentOrNull ?: return null
        return try {
            Json.parseToJsonElement(component).jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim()
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private data class ModelKey(val itemId: String, val modelData: Long)

    private companion object {
        fun indexByModel(cards: CardCatalog): Map<ModelKey, CatalogCard> {
            val byModel = mutableMapOf<ModelKey, CatalogCard>()
            cards.slugs.map { cards.require(it) }.forEach { card ->
                val model = (card.tag[MODEL_DATA] as? JsonPrimitive)?.longOrNull
                    ?: error("Card ${card.slug} has no numeric $MODEL_DATA")
                val duplicate = byModel.put(ModelKey(card.id, model), card)
                check(duplicate == null) { "Cards ${duplicate?.slug} and ${card.slug} share the model data $model" }
            }
            return byModel
        }
    }
}

/** What `card-audit` writes to its report file: the result and what it was run against. */
@Serializable
data class CardAuditReport(
    val timestamp: String,
    val server: String,
    val dimension: String,
    val league: String,
    val box: ReportBox,
    val allContainers: Boolean,
    val result: CardAuditResult,
)
