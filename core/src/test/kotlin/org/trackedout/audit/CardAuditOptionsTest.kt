package org.trackedout.audit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.trackedout.rewrite.BoxBounds

class CardAuditOptionsTest {
    @Test
    fun `no options audit the dungeon box of hoppers`() {
        val options = CardAuditOptions.parse(null)

        assertEquals(CardAuditOptions(BoxBounds.DUNGEON, null, false), options)
    }

    @Test
    fun `the box and league can be set`() {
        val options = CardAuditOptions.parse("box=1,2,3,4,5,6 league=do2-s2-comp")

        assertEquals(CardAuditOptions(BoxBounds(1, 2, 3, 4, 5, 6), "do2-s2-comp", false), options)
    }

    @Test
    fun `hoppers only is the default`() {
        assertFalse(CardAuditOptions.parse("league=do2-s2-comp").allContainers)
    }

    @Test
    fun `all is a subcommand, not an option`() {
        assertThrows(IllegalArgumentException::class.java) { CardAuditOptions.parse("all") }
    }

    @Test
    fun `an unknown option is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { CardAuditOptions.parse("minecarts") }
    }
}
