package org.trackedout

import java.net.InetAddress

private const val DUNGEON_POD_PREFIX = "dungeon-"
private const val K3S_DUNGEON_NAME_PREFIX = "d8"
private const val DUNGEON_NUMBER_WIDTH = 2

/**
 * What the server's entrypoint tells Agronet about itself. A variable that is unset or empty reads as absent.
 * [env] and [hostName] are parameters so a test can supply them.
 */
class AgronetEnvironment(
    private val env: Map<String, String> = System.getenv(),
    private val hostName: () -> String = { InetAddress.getLocalHost().hostName },
) {
    /** The k3s pod `dungeon-14` is `d814` to the API, any other name is used as it is. */
    val serverName: String
        get() = toServerName(value("SERVER_NAME") ?: hostName())

    val dungaApiPath: String
        get() = value("DUNGA_API") ?: DEFAULT_API_PATH

    /** The world slug the API routes dungeon claims by */
    val dungeonType: String
        get() = value("DUNGEON_TYPE") ?: DEFAULT_DUNGEON_TYPE

    val worldSlug: String?
        get() = value("WORLD_SLUG")

    val worldSnapshot: String?
        get() = value("WORLD_SNAPSHOT")

    /** Set on sandboxes, which play one league */
    val leagueSlug: String?
        get() = value("LEAGUE_SLUG")

    /** True on the dev cluster (burn), whose entrypoint sets ENV_NAME=dev */
    val isDevCluster: Boolean
        get() = value("ENV_NAME") == DEV_ENVIRONMENT

    fun applyTo(runContext: RunContext) {
        runContext.serverName = serverName
        runContext.dungeonType = dungeonType
        runContext.worldSlug = worldSlug
        runContext.worldSnapshot = worldSnapshot
    }

    private fun value(key: String): String? = env[key]?.takeIf { it.isNotEmpty() }

    companion object {
        const val DEFAULT_API_PATH = "http://localhost:3000/v1"
        const val DEFAULT_DUNGEON_TYPE = "default"
        const val DEV_ENVIRONMENT = "dev"

        fun toServerName(rawName: String): String {
            if (!rawName.contains(DUNGEON_POD_PREFIX)) {
                return rawName
            }
            val dungeonNumber = rawName.replace(DUNGEON_POD_PREFIX, "")
            return K3S_DUNGEON_NAME_PREFIX + dungeonNumber.padStart(DUNGEON_NUMBER_WIDTH, '0')
        }
    }
}
