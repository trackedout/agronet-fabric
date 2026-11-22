package org.trackedout

import org.trackedout.client.infrastructure.Serializer
import org.trackedout.client.models.Catalog
import org.trackedout.data.LeagueCatalog

/**
 * `catalog/do2-s2-comp.json` is the cards of the `do2-s2-comp` catalog document, as authored in
 * tracked-out-specs (`out/catalog/do2-s2-comp.json`) and served by `GET /v1/catalog/do2-s2-comp` on burn,
 * with its artifacts, items and lobby entries left out. The API sorts the keys of a card's tag, the
 * authored order is kept here because the card hover SNBT follows it.
 */
object CatalogFixture {
    const val SLUG = "do2-s2-comp"

    fun document(): Catalog {
        val text = CatalogFixture::class.java.classLoader.getResourceAsStream("catalog/$SLUG.json")!!
            .bufferedReader().use { it.readText() }
        return Serializer.moshi.adapter(Catalog::class.java).fromJson(text)!!
    }

    fun load(): LeagueCatalog = LeagueCatalog.from(document())
}
