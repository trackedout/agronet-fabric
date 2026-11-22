package org.trackedout.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.CatalogFixture
import org.trackedout.client.infrastructure.ClientException
import org.trackedout.client.models.Catalog
import java.io.IOException

class CatalogStoreTest {
    private val fixture = CatalogFixture.document()
    private val fetched = mutableListOf<String>()

    private fun store(
        worldLeagues: List<String> = listOf(fixture.slug),
        fetch: (String) -> Catalog = { fixture.copy(slug = it) },
    ) = CatalogStore(
        fetch = { slug -> fetched += slug; fetch(slug) },
        worldLeagueSlugs = { worldLeagues },
        retryDelayMillis = 0,
    )

    @Test
    fun `a league is fetched once and then served from memory`() {
        val store = store()

        assertSame(store.get("do2-s2-comp"), store.get("do2-s2-comp"))
        assertEquals(listOf("do2-s2-comp"), fetched)
    }

    @Test
    fun `refresh fetches again and replaces the catalog`() {
        val store = store()
        val first = store.get("do2-s2-comp")

        val second = store.refresh("do2-s2-comp")

        assertEquals(2, fetched.size)
        assertSame(second, store.get("do2-s2-comp"))
        assertTrue(first !== second)
    }

    @Test
    fun `a failing fetch is retried until it succeeds`() {
        var failures = 2
        val store = store { slug -> if (failures-- > 0) throw IOException("down") else fixture.copy(slug = slug) }

        store.get("do2-s2-comp")

        assertEquals(3, fetched.size)
    }

    @Test
    fun `a fetch that keeps failing is refused after the retries`() {
        val store = store { throw IOException("down") }

        val failure = assertThrows(CatalogUnavailableException::class.java) { store.get("do2-s2-comp") }

        assertEquals(RETRY_ATTEMPTS, fetched.size)
        assertTrue(failure.message!!.contains("do2-s2-comp could not be loaded: down"))
    }

    @Test
    fun `a failed refresh keeps no catalog`() {
        val store = store { throw IOException("down") }

        assertThrows(CatalogUnavailableException::class.java) { store.refresh("do2-s2-comp") }
        assertThrows(CatalogUnavailableException::class.java) { store.get("do2-s2-comp") }
    }

    @Test
    fun `a document for another league is refused`() {
        val store = store { fixture.copy(slug = "do2-s3-comp") }

        assertThrows(CatalogUnavailableException::class.java) { store.get("do2-s2-comp") }
    }

    @Test
    fun `preload loads every league of the world`() {
        val store = store(worldLeagues = listOf("do2-s2-comp", "do2-s2-practice"))

        store.preloadWorld()

        assertEquals(listOf("do2-s2-comp", "do2-s2-practice"), fetched)
    }

    @Test
    fun `world catalog is the shared catalog of the world's leagues`() {
        val store = store(worldLeagues = listOf("do2-s2-comp", "do2-s2-practice"))

        assertEquals("do2-s2-comp", store.forWorld().slug)
    }

    @Test
    fun `world catalog fails when the leagues disagree on cards`() {
        val store = store(worldLeagues = listOf("do2-s2-comp", "do2-s2-practice")) { slug ->
            if (slug == "do2-s2-practice") fixture.copy(slug = slug, cards = emptyMap()) else fixture.copy(slug = slug)
        }

        val failure = assertThrows(CatalogUnavailableException::class.java) { store.forWorld() }

        assertTrue(failure.message!!.contains("do2-s2-comp and do2-s2-practice"))
    }

    @Test
    fun `a league without a catalog is reported as absent and not retried`() {
        val store = store { throw ClientException("Not found", 404) }

        assertNull(store.refreshIfPresent("hungry-hermits"))

        assertEquals(1, fetched.size)
        assertFalse(store.hasCatalog("hungry-hermits"))
    }

    @Test
    fun `asking for the catalog of a league that has none is refused`() {
        val store = store { throw ClientException("Not found", 404) }

        val failure = assertThrows(CatalogUnavailableException::class.java) { store.get("hungry-hermits") }

        assertTrue(failure.message!!.contains("hungry-hermits has no catalog"))
    }

    @Test
    fun `a client error other than not found is retried and refused`() {
        val store = store { throw ClientException("Forbidden", 403) }

        assertThrows(CatalogUnavailableException::class.java) { store.refreshIfPresent("do2-s2-comp") }

        assertEquals(RETRY_ATTEMPTS, fetched.size)
    }

    @Test
    fun `a catalog that has been removed is forgotten on refresh`() {
        var removed = false
        val store = store { slug -> if (removed) throw ClientException("Not found", 404) else fixture.copy(slug = slug) }
        store.get("do2-s2-comp")
        removed = true

        assertNull(store.refreshIfPresent("do2-s2-comp"))

        assertFalse(store.hasCatalog("do2-s2-comp"))
    }

    @Test
    fun `preload skips leagues without a catalog`() {
        val store = store(worldLeagues = listOf("hungry-hermits")) { throw ClientException("Not found", 404) }

        store.preloadWorld()

        assertFalse(store.hasCatalog("hungry-hermits"))
    }

    @Test
    fun `world catalog fails when the world has no leagues`() {
        assertThrows(CatalogUnavailableException::class.java) { store(worldLeagues = emptyList()).forWorld() }
    }
}
