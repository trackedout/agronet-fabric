package org.trackedout.run

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.trackedout.RunContext
import org.trackedout.client.infrastructure.ClientException
import org.trackedout.client.models.Claim
import org.trackedout.data.CatalogStore
import org.trackedout.data.CatalogUnavailableException

class RunClaimLoaderTest {
    private class FakeClaimStore(val claims: List<Claim>) : ClaimStore {
        var markedInUse: Triple<Claim, String, Map<String, String>>? = null
        override fun acquiredClaimsOf(server: String) = claims
        override fun markInUse(claim: Claim, server: String, metadata: Map<String, String>) {
            markedInUse = Triple(claim, server, metadata)
        }
    }

    private var leagueRefreshes = 0
    private val refreshLeagues = { leagueRefreshes++; Unit }

    private val fetchedCatalogs = mutableListOf<String>()

    // A league without a catalog, as every league that is not Decked Out
    private val catalogs = CatalogStore(
        fetch = { slug -> fetchedCatalogs += slug; throw ClientException("Not found", 404) },
        worldLeagueSlugs = { emptyList() },
        retryDelayMillis = 0,
    )

    @BeforeEach
    fun setUp() {
        RunContext.serverName = "d801"
        RunContext.worldSlug = "hungry-hermits"
        RunContext.catalogStore = catalogs
    }

    @AfterEach
    fun reset() {
        RunContext.serverName = "unknown"
        RunContext.worldSlug = null
        RunContext.initialized = false
        RunContext.runLeague = null
        RunContext.claimOwner = null
        RunContext.runPlayers = emptySet()
    }

    private fun claim(player: String, vararg metadata: Pair<String, String>) =
        Claim(id = "claim-1", player = player, state = "acquired", type = "dungeon", claimant = "d801", metadata = metadata.toMap())

    @Test
    fun `the claim of the owner starts the run`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits", "run-id" to "run-7")))

        val loaded = RunClaimLoader(store, catalogs, refreshLeagues).load("Ann")

        assertTrue(loaded)
        assertTrue(RunContext.initialized)
        assertEquals("Ann", RunContext.claimOwner)
        assertEquals(setOf("Ann"), RunContext.runPlayers)
        assertEquals("hungry-hermits", RunContext.runLeague)
        assertEquals("run-7", RunContext.runId)
    }

    @Test
    fun `a party member loads the claim of the owner for everyone`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits", "party-players" to "Bob,Cy")))

        RunClaimLoader(store, catalogs, refreshLeagues).load("Cy")

        assertEquals(setOf("Ann", "Bob", "Cy"), RunContext.runPlayers)
        assertEquals("Ann", RunContext.claimOwner)
        assertEquals("hungry-hermits", RunContext.playerContext("Bob")["slug"])
    }

    @Test
    fun `the claim is marked in use with the world metadata`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits")))

        RunClaimLoader(store, catalogs, refreshLeagues).load("Ann")

        val (marked, server, metadata) = store.markedInUse!!
        assertEquals("claim-1", marked.id)
        assertEquals("d801", server)
        assertEquals(mapOf("slug" to "hungry-hermits", "world" to "hungry-hermits"), metadata)
    }

    @Test
    fun `a league without a catalog still starts the run`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits")))

        RunClaimLoader(store, catalogs, refreshLeagues).load("Ann")

        assertEquals(listOf("hungry-hermits"), fetchedCatalogs)
        assertFalse(RunContext.runHasCatalog())
    }

    @Test
    fun `the leagues are refreshed when the claim loads`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits")))

        RunClaimLoader(store, catalogs, refreshLeagues).load("Ann")

        assertEquals(1, leagueRefreshes)
    }

    @Test
    fun `a league refresh failure refuses the run`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits")))
        val loader = RunClaimLoader(store, catalogs) { throw ClientException("Down", 503) }

        assertThrows(CatalogUnavailableException::class.java) { loader.load("Ann") }

        assertNull(store.markedInUse)
    }

    @Test
    fun `a player without a claim does not start the run`() {
        val store = FakeClaimStore(listOf(claim("Ann", "slug" to "hungry-hermits")))

        val loaded = RunClaimLoader(store, catalogs, refreshLeagues).load("Zed")

        assertFalse(loaded)
        assertFalse(RunContext.initialized)
        assertNull(store.markedInUse)
    }
}
