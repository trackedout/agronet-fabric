package org.trackedout

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RunContextWorldMetadataTest {
    @AfterEach
    fun reset() {
        RunContext.worldSlug = null
        RunContext.worldSnapshot = null
    }

    @Test
    fun `world metadata is empty when the entrypoint exported nothing`() {
        assertEquals(emptyMap<String, String>(), RunContext.worldMetadata())
    }

    @Test
    fun `world metadata carries world and snapshot keys`() {
        RunContext.worldSlug = "do2-s2"
        RunContext.worldSnapshot = "snapshots/season-2/do2-s2.zip"

        assertEquals(
            mapOf("world" to "do2-s2", "snapshot" to "snapshots/season-2/do2-s2.zip"),
            RunContext.worldMetadata(),
        )
    }

    @Test
    fun `world metadata omits the snapshot when only the world is known`() {
        RunContext.worldSlug = "do2-s2"

        assertEquals(mapOf("world" to "do2-s2"), RunContext.worldMetadata())
    }
}
