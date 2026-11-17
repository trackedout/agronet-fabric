package org.trackedout.cards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * A card from Cards.json. [tag] keeps the file's key order because the hover
 * item SNBT the Brilliance generators emit follows that order.
 */
data class CatalogCard(
    val slug: String,
    val shorthand: String,
    val id: String,
    val name: String,
    val tag: JsonObject,
)

class CardCatalog(private val cardsBySlug: Map<String, CatalogCard>) {
    val slugs: Set<String>
        get() = cardsBySlug.keys

    fun find(slug: String): CatalogCard? = cardsBySlug[slug]

    fun require(slug: String): CatalogCard =
        find(slug) ?: error("Card $slug not found in card data")

    companion object {
        const val BUNDLED_RESOURCE = "data/brilliance-data/cards.json"

        fun parse(cardsJson: String): CardCatalog {
            val cards = Json.parseToJsonElement(cardsJson).jsonObject.mapValues { (slug, value) ->
                val card = value.jsonObject
                CatalogCard(
                    slug = slug,
                    shorthand = card.getValue("shorthand").jsonPrimitive.content,
                    id = card.getValue("id").jsonPrimitive.content,
                    name = card.getValue("name").jsonPrimitive.content,
                    tag = card.getValue("tag").jsonObject,
                )
            }
            return CardCatalog(cards)
        }

        fun fromFile(file: File): CardCatalog = parse(file.readText())

        fun fromBundledResource(): CardCatalog {
            val stream = CardCatalog::class.java.classLoader.getResourceAsStream(BUNDLED_RESOURCE)
                ?: error("Bundled card data $BUNDLED_RESOURCE not found")
            return parse(stream.bufferedReader().use { it.readText() })
        }
    }
}
