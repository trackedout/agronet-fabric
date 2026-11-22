package org.trackedout.cards

import kotlinx.serialization.json.JsonObject

/**
 * A card of a league's catalog. [tag] keeps the document's key order because the hover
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
}
