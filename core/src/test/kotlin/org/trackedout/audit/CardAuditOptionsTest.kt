package org.trackedout.audit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.trackedout.rewrite.BoxBounds

class CardAuditOptionsTest {
    @Test
    fun `no options audit the dungeon box of hoppers`() {
        val options = CardAuditOptions.parse(null)

        assertEquals(CardAuditOptions(BoxBounds.DUNGEON, null, false), options)
    }

    @Test
    fun `the box league and all containers can be set`() {
        val options = CardAuditOptions.parse("box=1,2,3,4,5,6 league=do2-s2-comp all")

        assertEquals(CardAuditOptions(BoxBounds(1, 2, 3, 4, 5, 6), "do2-s2-comp", true), options)
    }

    @Test
    fun `hoppers only is the default`() {
        assertFalse(CardAuditOptions.parse("league=do2-s2-comp").allContainers)
    }

    @Test
    fun `all is set by the keyword`() {
        assertTrue(CardAuditOptions.parse("all").allContainers)
    }

    @Test
    fun `an unknown option is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { CardAuditOptions.parse("minecarts") }
    }
}
