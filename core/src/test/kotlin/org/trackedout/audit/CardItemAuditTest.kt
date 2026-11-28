package org.trackedout.audit

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.CatalogFixture
import org.trackedout.cards.CatalogCard
import org.trackedout.rewrite.BoxBounds

class CardItemAuditTest {
    private val cards = CatalogFixture.load().cardCatalog
    private val audit = CardItemAudit(cards)

    private fun stackOf(card: CatalogCard, x: Int = 0, tag: JsonObject? = card.tag, container: String = "minecraft:hopper") =
        ScannedStack(container, x, 10, 0, 0, card.id, tag)

    private fun everyCard() = cards.slugs.mapIndexed { index, slug -> stackOf(cards.require(slug), x = index) }

    private fun withoutKey(tag: JsonObject, key: String) = JsonObject(tag.filterKeys { it != key })

    @Test
    fun `a world with every card as the catalog has it is clean`() {
        assertTrue(audit.audit(everyCard()).clean)
    }

    @Test
    fun `a card without a stack in the world is reported`() {
        val result = audit.audit(everyCard().drop(1))

        assertEquals(1, result.cardsWithoutStack.size)
    }

    @Test
    fun `a stack with another colour than its card is a mismatch of that card`() {
        val card = cards.require("chill_step")
        val nameFormat = card.tag["NameFormat"] as JsonObject
        val recoloured = JsonObject(card.tag + ("NameFormat" to JsonObject(nameFormat + ("color" to JsonPrimitive("#000000")))))

        val result = audit.audit(everyCard() + stackOf(card, x = 100, tag = recoloured))

        assertEquals(listOf("chill_step"), result.mismatchedCards)
    }

    @Test
    fun `a mismatch names the field that differs`() {
        val card = cards.require("chill_step")
        val nameFormat = card.tag["NameFormat"] as JsonObject
        val recoloured = JsonObject(card.tag + ("NameFormat" to JsonObject(nameFormat + ("color" to JsonPrimitive("#000000")))))

        val result = audit.audit(listOf(stackOf(card, tag = recoloured)))

        assertEquals(listOf("NameFormat.color"), result.mismatches.single().differences.map { it.path })
    }

    @Test
    fun `a mismatch keeps where the stack is`() {
        val card = cards.require("chill_step")

        val result = audit.audit(listOf(stackOf(card, x = 7, tag = withoutKey(card.tag, "tracked"))))

        assertEquals(StackLocation("minecraft:hopper", 7, 10, 0, 0), result.mismatches.single().location)
    }

    @Test
    fun `a mismatched stack still counts as the card being present`() {
        val card = cards.require("chill_step")

        val result = audit.audit(listOf(stackOf(card, tag = withoutKey(card.tag, "tracked"))))

        assertFalse("chill_step" in result.cardsWithoutStack)
    }

    @Test
    fun `a stack named like a card with other model data is reported`() {
        val card = cards.require("chill_step")
        val otherModel = JsonObject(card.tag + ("CustomModelData" to JsonPrimitive(9999)))

        val result = audit.audit(listOf(stackOf(card, tag = otherModel)))

        assertEquals(listOf(WrongModelData("chill_step", StackLocation("minecraft:hopper", 0, 10, 0, 0), 9999)), result.namedLikeCardWithWrongModelData)
    }

    @Test
    fun `an iron nugget with model data of no card is counted as unknown`() {
        val card = cards.require("chill_step")
        val unknown = JsonObject(mapOf("CustomModelData" to JsonPrimitive(9999)))

        val result = audit.audit(listOf(stackOf(card, tag = unknown), stackOf(card, tag = unknown)))

        assertEquals(mapOf("minecraft:iron_nugget:9999" to 2), result.unknownModelData)
    }

    @Test
    fun `an item that is no card item is ignored`() {
        val stone = ScannedStack("minecraft:hopper", 0, 0, 0, 0, "minecraft:stone", JsonObject(mapOf("CustomModelData" to JsonPrimitive(1))))

        val result = audit.audit(listOf(stone))

        assertTrue(result.unknownModelData.isEmpty())
    }

    @Test
    fun `a stack in a skipped area is not checked`() {
        val card = cards.require("chill_step")
        val skipping = CardItemAudit(cards, listOf(BoxBounds(0, 0, 0, 10, 20, 10)))

        val result = skipping.audit(listOf(stackOf(card, x = 5, tag = withoutKey(card.tag, "tracked"))))

        assertTrue(result.mismatches.isEmpty())
    }

    @Test
    fun `a skipped stack is counted as skipped`() {
        val card = cards.require("chill_step")
        val skipping = CardItemAudit(cards, listOf(BoxBounds(0, 0, 0, 10, 20, 10)))

        val result = skipping.audit(listOf(stackOf(card, x = 5), stackOf(card, x = 50)))

        assertEquals(1 to 1, result.skippedStacks to result.scannedStacks)
    }

    @Test
    fun `a card only in a skipped area has no stack`() {
        val card = cards.require("chill_step")
        val skipping = CardItemAudit(cards, listOf(BoxBounds(0, 0, 0, 10, 20, 10)))

        val result = skipping.audit(listOf(stackOf(card, x = 5)))

        assertTrue("chill_step" in result.cardsWithoutStack)
    }

    @Test
    fun `a stack in a chest that only misses tracked is a mismatch`() {
        val card = cards.require("chill_step")

        val result = audit.audit(listOf(stackOf(card, tag = withoutKey(card.tag, "tracked"), container = "minecraft:chest")))

        assertEquals(listOf("chill_step"), result.mismatchedCards)
    }
}
