package org.trackedout

import org.slf4j.LoggerFactory
import org.trackedout.data.CatalogStore
import org.trackedout.data.CatalogUnavailableException
import org.trackedout.data.LeagueRegistry

/** Start-up that every Minecraft version does the same way: the run context, the leagues and the catalogs */
class AgronetBootstrap(
    private val environment: AgronetEnvironment,
    private val apis: ApiClients,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    fun initialize() {
        environment.applyTo(RunContext)
        logger.info("Agronet server name: ${RunContext.serverName} (run ID: ${RunContext.runId})")
        logger.info("Dunga-dunga API path: ${environment.dungaApiPath}")
        logWorldInfo()

        LeagueRegistry.leaguesApi = apis.leagues
        RunContext.catalogStore = CatalogStore(apis.catalog::catalogSlugGet, ::worldLeagueSlugs)
        preloadCatalogs()
    }

    // A sandbox plays its one league, otherwise the leagues that share this server's world
    private fun worldLeagueSlugs(): List<String> {
        environment.leagueSlug?.let { return listOf(it) }
        val world = environment.worldSlug ?: return emptyList()
        if (LeagueRegistry.slugsInWorld(world).isEmpty()) {
            refreshLeagues()
        }
        return LeagueRegistry.slugsInWorld(world)
    }

    private fun refreshLeagues() {
        try {
            LeagueRegistry.refresh()
        } catch (e: Exception) {
            throw CatalogUnavailableException("Leagues could not be loaded: ${e.message}", e)
        }
    }

    // Failures are logged here and retried when a run starts or a card command needs the catalog
    private fun preloadCatalogs() {
        try {
            refreshLeagues()
        } catch (e: CatalogUnavailableException) {
            logger.error("League registry preload failed: ${e.message}", e)
        }
        try {
            RunContext.catalogStore.preloadWorld()
        } catch (e: CatalogUnavailableException) {
            logger.error("Catalog preload failed, cards stay unavailable until a run or a command loads them: ${e.message}", e)
        }
    }

    private fun logWorldInfo() {
        if (environment.worldSlug == null || environment.worldSnapshot == null) {
            logger.info(
                "WORLD_SLUG / WORLD_SNAPSHOT not fully set (world: ${environment.worldSlug}, snapshot: ${environment.worldSnapshot}), " +
                    "omitting missing keys from run metadata"
            )
        } else {
            logger.info("World: ${environment.worldSlug}, snapshot: ${environment.worldSnapshot}")
        }
    }
}
