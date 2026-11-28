package org.trackedout

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RunContextCoopJoinerTest {
    @AfterEach
    fun reset() {
        RunContext.initialized = false
        RunContext.claimOwner = null
    }

    @Test
    fun `a player who is not the owner of an initialized run is a co-op joiner`() {
        RunContext.initialized = true
        RunContext.claimOwner = "Ann"

        assertTrue(RunContext.isCoopJoiner("Bob"))
    }

    @Test
    fun `the owner of the run is not a co-op joiner`() {
        RunContext.initialized = true
        RunContext.claimOwner = "Ann"

        assertFalse(RunContext.isCoopJoiner("Ann"))
    }

    @Test
    fun `nobody is a co-op joiner before the run is initialized`() {
        assertFalse(RunContext.isCoopJoiner("Bob"))
    }
}
