package org.trackedout

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgronetEnvironmentTest {
    @AfterEach
    fun resetRunContext() {
        RunContext.serverName = "unknown"
        RunContext.dungeonType = "default"
        RunContext.worldSlug = null
        RunContext.worldSnapshot = null
    }

    private fun environment(vararg variables: Pair<String, String>, hostName: String = "host-1") =
        AgronetEnvironment(variables.toMap()) { hostName }

    @Test
    fun `a k3s dungeon pod name becomes a padded dungeon name`() {
        assertEquals("d801", environment("SERVER_NAME" to "dungeon-1").serverName)
    }

    @Test
    fun `a two digit pod number is not padded`() {
        assertEquals("d814", environment("SERVER_NAME" to "dungeon-14").serverName)
    }

    @Test
    fun `any other server name is used as it is`() {
        assertEquals("s400", environment("SERVER_NAME" to "s400").serverName)
    }

    @Test
    fun `the host name is the server name when none is set`() {
        assertEquals("host-1", environment().serverName)
    }

    @Test
    fun `an empty variable counts as unset`() {
        assertEquals("host-1", environment("SERVER_NAME" to "").serverName)
        assertNull(environment("WORLD_SLUG" to "").worldSlug)
    }

    @Test
    fun `the api path and dungeon type have defaults`() {
        val environment = environment()

        assertEquals("http://localhost:3000/v1", environment.dungaApiPath)
        assertEquals("default", environment.dungeonType)
    }

    @Test
    fun `world and league come from the entrypoint`() {
        val environment = environment("WORLD_SLUG" to "hungry-hermits", "WORLD_SNAPSHOT" to "restic:hh@abc", "LEAGUE_SLUG" to "hungry-hermits")

        assertEquals("hungry-hermits", environment.worldSlug)
        assertEquals("restic:hh@abc", environment.worldSnapshot)
        assertEquals("hungry-hermits", environment.leagueSlug)
    }

    @Test
    fun `applying the environment sets the run context`() {
        environment("SERVER_NAME" to "dungeon-2", "DUNGEON_TYPE" to "do2-s2", "WORLD_SLUG" to "do2-s2").applyTo(RunContext)

        assertEquals("d802", RunContext.serverName)
        assertEquals("do2-s2", RunContext.dungeonType)
        assertEquals("do2-s2", RunContext.worldSlug)
        assertNull(RunContext.worldSnapshot)
    }

    @Test
    fun `ENV_NAME dev is the dev cluster`() {
        assertTrue(environment("ENV_NAME" to "dev").isDevCluster)
    }

    @Test
    fun `a server without ENV_NAME is not on the dev cluster`() {
        assertFalse(environment().isDevCluster)
    }
}
