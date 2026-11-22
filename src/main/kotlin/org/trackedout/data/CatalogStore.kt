package org.trackedout.data

import org.slf4j.LoggerFactory
import org.trackedout.client.models.Catalog
import java.util.concurrent.ConcurrentHashMap

class CatalogUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Catalogs by league slug. [get] fetches a league the first time it is asked for, [refresh] always fetches.
 * Fetching retries and then throws [CatalogUnavailableException], there is no other source of card data.
 */
class CatalogStore(
    private val fetch: (slug: String) -> Catalog,
    private val worldLeagueSlugs: () -> List<String>,
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
) {
    private val logger = LoggerFactory.getLogger("CatalogStore")
    private val catalogs = ConcurrentHashMap<String, LeagueCatalog>()

    fun get(slug: String): LeagueCatalog = catalogs[slug] ?: refresh(slug)

    fun refresh(slug: String): LeagueCatalog {
        val document = try {
            retrying("load catalog $slug", logger, delayMillis = retryDelayMillis) { fetch(slug) }
        } catch (e: Exception) {
            throw CatalogUnavailableException("Catalog $slug could not be loaded: ${e.message}", e)
        }
        if (document.slug != slug) {
            throw CatalogUnavailableException("Asked for catalog $slug but received ${document.slug}")
        }
        val catalog = try {
            LeagueCatalog.from(document)
        } catch (e: IllegalStateException) {
            throw CatalogUnavailableException("Catalog $slug is invalid: ${e.message}", e)
        }
        catalogs[slug] = catalog
        logger.info("Loaded catalog $slug with ${catalog.cards.size} cards")
        return catalog
    }

    /** Loads every league of this server's world, for startup. */
    fun preloadWorld() {
        requireWorldLeagues().forEach { refresh(it) }
    }

    /** The catalog for code that runs without a run. Fails when the world's leagues disagree on their cards. */
    fun forWorld(): LeagueCatalog {
        val world = requireWorldLeagues().map { get(it) }
        val differing = world.drop(1).firstOrNull { !world.first().hasSameCardsAs(it) }
        if (differing != null) {
            throw CatalogUnavailableException("Cards differ between leagues ${world.first().slug} and ${differing.slug} in this world, a league must be named")
        }
        return world.first()
    }

    private fun requireWorldLeagues(): List<String> =
        worldLeagueSlugs().ifEmpty {
            throw CatalogUnavailableException("No leagues are known for this server's world, check WORLD_SLUG, LEAGUE_SLUG and the leagues API")
        }
}
