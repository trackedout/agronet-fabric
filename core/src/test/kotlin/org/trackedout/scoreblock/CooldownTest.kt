package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CooldownTest {
    private val cooldown = Cooldown()

    @Test
    fun `the first use is always allowed, even with a cooldown`() {
        assertTrue(cooldown.tryUse(nowTick = 5_000, cooldownTicks = 100))
    }

    @Test
    fun `the first use is allowed at tick zero`() {
        assertTrue(cooldown.tryUse(nowTick = 0, cooldownTicks = 20))
    }

    @Test
    fun `no cooldown allows every use`() {
        assertTrue(cooldown.tryUse(10, 0))
        assertTrue(cooldown.tryUse(10, 0))
    }

    @Test
    fun `a use inside the cooldown is refused`() {
        cooldown.tryUse(100, 20)

        assertFalse(cooldown.tryUse(119, 20))
    }

    @Test
    fun `a refused use does not restart the cooldown`() {
        cooldown.tryUse(100, 20)
        cooldown.tryUse(110, 20)

        assertTrue(cooldown.tryUse(120, 20))
    }

    @Test
    fun `a use after the cooldown is allowed`() {
        cooldown.tryUse(100, 20)

        assertTrue(cooldown.tryUse(120, 20))
    }

    @Test
    fun `forcing starts the cooldown`() {
        cooldown.force(100)

        assertFalse(cooldown.tryUse(110, 20))
    }
}
