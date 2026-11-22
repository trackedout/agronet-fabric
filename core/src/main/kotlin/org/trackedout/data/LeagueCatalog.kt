package org.trackedout.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.trackedout.cards.CardCatalog
import org.trackedout.cards.CatalogCard
import org.trackedout.client.models.Catalog
import org.trackedout.client.models.CatalogCard as ApiCatalogCard

private val tagJson = Json { ignoreUnknownKeys = true }

/**
 * One league's cards, parsed from its catalog document. [cards] is keyed by the catalog key
 * (`<namespace>:<name>`) and [cardCatalog] by the bare card name, which is what commands use.
 */
class LeagueCatalog(
    val slug: String,
    val cards: Map<String, BrillianceCard>,
    val cardCatalog: CardCatalog,
) {
    /** Two leagues of one world share their cards, except for text such as the lore's league name. */
    fun hasSameCardsAs(other: LeagueCatalog): Boolean =
        cards.mapValues { it.value.copy(lore = null) } == other.cards.mapValues { it.value.copy(lore = null) }

    companion object {
        private const val NAMESPACE_SEPARATOR = ':'

        fun from(catalog: Catalog): LeagueCatalog {
            val cards = catalog.cards.mapValues { (key, card) -> toBrillianceCard(key, card) }
            val catalogCards = catalog.cards.entries.associate { (key, card) ->
                key.substringAfter(NAMESPACE_SEPARATOR) to toCatalogCard(key, card)
            }
            check(catalogCards.size == cards.size) { "Catalog ${catalog.slug} has cards whose names collide across namespaces" }
            return LeagueCatalog(catalog.slug, cards, CardCatalog(catalogCards))
        }

        private fun toCatalogCard(key: String, card: ApiCatalogCard) = CatalogCard(
            slug = key.substringAfter(NAMESPACE_SEPARATOR),
            shorthand = card.shorthand,
            id = card.id,
            name = card.name,
            tag = tagOf(key, card),
        )

        private fun toBrillianceCard(key: String, card: ApiCatalogCard): BrillianceCard {
            val tag = tagOf(key, card)
            return BrillianceCard(
                shorthand = card.shorthand,
                name = card.name,
                id = card.id,
                tag = tagJson.decodeFromJsonElement(Tag.serializer(), tag),
                tagRaw = tag.toString(),
                maxCopies = card.maxCopies,
                emberValue = card.emberValue?.intValueExact(),
                isEthereal = card.ethereal ?: false,
                lore = card.lore,
            )
        }

        private fun tagOf(key: String, card: ApiCatalogCard): JsonObject =
            toJson(key, card.tag) as? JsonObject ?: error("Card $key has a tag that is not an object")

        // Moshi reads every number as a Double and keeps the document's key order, which the SNBT output follows
        private fun toJson(key: String, value: Any?): JsonElement = when (value) {
            is Map<*, *> -> JsonObject(value.entries.associate { (name, child) -> name as String to toJson(key, child) })
            is List<*> -> JsonArray(value.map { toJson(key, it) })
            is String -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Double -> {
                check(value % 1.0 == 0.0) { "Card $key has a non-integer tag number: $value" }
                JsonPrimitive(value.toLong())
            }
            else -> error("Card $key has an unsupported tag value: $value")
        }
    }
}
