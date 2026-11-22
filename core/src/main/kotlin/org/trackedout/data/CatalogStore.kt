package org.trackedout.data

import org.slf4j.LoggerFactory
import org.trackedout.client.infrastructure.ClientException
import org.trackedout.client.models.Catalog
import java.util.concurrent.ConcurrentHashMap

private const val HTTP_NOT_FOUND = 404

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

    /** True when the league's catalog has been loaded, which a league that is not Decked Out never has. */
    fun hasCatalog(slug: String): Boolean = catalogs.containsKey(slug)

    fun refresh(slug: String): LeagueCatalog =
        refreshIfPresent(slug) ?: throw CatalogUnavailableException("League $slug has no catalog")

    /** Returns null when the API has no catalog for the league. Any other failure throws [CatalogUnavailableException]. */
    fun refreshIfPresent(slug: String): LeagueCatalog? {
        val document = fetchDocument(slug)
        if (document == null) {
            catalogs.remove(slug)
            logger.info("League $slug has no catalog")
            return null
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

    /** Loads the catalog of every league of this server's world that has one, for startup. */
    fun preloadWorld() {
        requireWorldLeagues().forEach { refreshIfPresent(it) }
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

    private fun fetchDocument(slug: String): Catalog? =
        try {
            retrying("load catalog $slug", logger, delayMillis = retryDelayMillis) { fetchOrNullWhenAbsent(slug) }
        } catch (e: Exception) {
            throw CatalogUnavailableException("Catalog $slug could not be loaded: ${e.message}", e)
        }

    // A missing catalog is a definite answer, so it is not retried
    private fun fetchOrNullWhenAbsent(slug: String): Catalog? =
        try {
            fetch(slug)
        } catch (e: ClientException) {
            if (e.statusCode == HTTP_NOT_FOUND) null else throw e
        }

    private fun requireWorldLeagues(): List<String> =
        worldLeagueSlugs().ifEmpty {
            throw CatalogUnavailableException("No leagues are known for this server's world, check WORLD_SLUG, LEAGUE_SLUG and the leagues API")
        }
}
