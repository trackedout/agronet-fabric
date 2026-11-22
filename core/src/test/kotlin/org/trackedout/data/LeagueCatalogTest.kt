package org.trackedout.data

import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.CatalogFixture
import org.trackedout.cards.Snbt
import org.trackedout.client.models.Catalog

class LeagueCatalogTest {
    private val catalog = CatalogFixture.load()

    @Test
    fun `cards are keyed by namespaced key and found by bare name`() {
        assertTrue("do2:moment_of_clarity" in catalog.cards)
        assertEquals("MOC", catalog.cards.find("moment_of_clarity")?.shorthand)
    }

    @Test
    fun `cards are found by shorthand`() {
        assertEquals("do2:moment_of_clarity".substringAfter(':'), catalog.cardCatalog.require("moment_of_clarity").slug)
        assertEquals("✲ Moment of Clarity ✲", catalog.cards.find("MOC")?.name)
    }

    @Test
    fun `ethereal flag is read`() {
        assertTrue(catalog.cards.find("moment_of_clarity")!!.isEthereal)
    }

    @Test
    fun `non ethereal card is not ethereal`() {
        assertFalse(catalog.cards.find("adrenaline_rush")!!.isEthereal)
    }

    @Test
    fun `tag keeps the document key order`() {
        assertEquals(
            listOf("NameFormat", "CustomModelData", "CustomRoleplayData", "display", "tracked"),
            catalog.cardCatalog.require("adrenaline_rush").tag.keys.toList(),
        )
    }

    @Test
    fun `tag numbers stay integers`() {
        assertEquals("123", catalog.cardCatalog.require("adrenaline_rush").tag.getValue("CustomModelData").jsonPrimitive.content)
    }

    @Test
    fun `hover snbt writes integer model data`() {
        assertTrue("CustomModelData:123," in Snbt.cardItem(catalog.cardCatalog.require("adrenaline_rush")))
    }

    @Test
    fun `raw tag is valid json with the tag keys`() {
        val raw = kotlinx.serialization.json.Json.parseToJsonElement(catalog.cards.find("adrenaline_rush")!!.tagRaw!!)
        assertNotNull(raw)
    }

    @Test
    fun `ember value is read as an integer`() {
        assertEquals(32, catalog.cards.find("adrenaline_rush")!!.emberValue)
    }

    @Test
    fun `a fractional tag number is rejected`() {
        val card = CatalogFixture.document().cards.values.first()
        val fractional = card.copy(tag = mapOf("CustomModelData" to 1.5))

        val failure = assertThrows(IllegalStateException::class.java) {
            LeagueCatalog.from(catalog(mapOf("do2:fractional" to fractional)))
        }
        assertTrue(failure.message!!.contains("non-integer"))
    }

    @Test
    fun `cards with the same name in two namespaces are rejected`() {
        val card = CatalogFixture.document().cards.values.first()

        val failure = assertThrows(IllegalStateException::class.java) {
            LeagueCatalog.from(catalog(mapOf("do2:twin" to card, "other:twin" to card)))
        }
        assertTrue(failure.message!!.contains("collide"))
    }

    @Test
    fun `leagues differing only in lore have the same cards`() {
        val document = CatalogFixture.document()
        val reworded = document.copy(
            slug = "do2-s2-practice",
            cards = document.cards.mapValues { it.value.copy(lore = listOf("league text")) },
        )

        assertTrue(catalog.hasSameCardsAs(LeagueCatalog.from(reworded)))
    }

    @Test
    fun `leagues differing in a card field have different cards`() {
        val document = CatalogFixture.document()
        val changed = document.copy(
            slug = "do2-s2-practice",
            cards = document.cards.mapValues { it.value.copy(shorthand = "XXX") },
        )

        assertFalse(catalog.hasSameCardsAs(LeagueCatalog.from(changed)))
    }

    private fun catalog(cards: Map<String, org.trackedout.client.models.CatalogCard>) =
        Catalog(slug = "test", cards = cards, artifacts = emptyMap(), items = emptyMap(), lobby = emptyList())
}
