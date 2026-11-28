package org.trackedout.audit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CardAuditFindingsTest {
    private val here = StackLocation("minecraft:hopper", 1, 2, 3, 0)
    private val there = StackLocation("minecraft:hopper", 4, 5, 6, 0)
    private val colour = listOf(FieldDifference("NameFormat.color", "\"#80c71f\"", "\"#3c44aa\""), FieldDifference("display.Name.color", "\"#80c71f\"", "\"#3c44aa\""))
    private val tracked = listOf(FieldDifference("tracked", "0", null))

    private fun result(vararg mismatches: CardMismatch) = CardAuditResult(10, 0, 5, emptyList(), mismatches.toList(), emptyList(), emptyMap())

    @Test
    fun `stacks of a card that differ the same way are one group`() {
        val problems = result(CardMismatch("chill_step", here, colour), CardMismatch("chill_step", there, colour)).problemsByCard()

        assertEquals(listOf(MismatchGroup(colour, listOf(here, there))), problems.single().groups)
    }

    @Test
    fun `stacks of a card that differ in other ways are separate groups`() {
        val problems = result(CardMismatch("chill_step", here, colour), CardMismatch("chill_step", there, tracked)).problemsByCard()

        assertEquals(2, problems.single().groups.size)
    }

    @Test
    fun `problems are ordered by card`() {
        val problems = result(CardMismatch("sneak", here, tracked), CardMismatch("chill_step", there, tracked)).problemsByCard()

        assertEquals(listOf("chill_step", "sneak"), problems.map { it.card })
    }

    @Test
    fun `a problem counts the stacks of all its groups`() {
        val problem = result(CardMismatch("chill_step", here, colour), CardMismatch("chill_step", there, tracked)).problemsByCard().single()

        assertEquals(2, problem.stackCount)
    }

    @Test
    fun `fields with the same expected and actual value are shared`() {
        assertEquals(listOf(SharedDifference(listOf("NameFormat.color", "display.Name.color"), "#80c71f", "#3c44aa")), colour.sharedByValue())
    }

    @Test
    fun `a missing field has no actual value`() {
        assertEquals(listOf(SharedDifference(listOf("tracked"), "0", null)), tracked.sharedByValue())
    }

    @Test
    fun `stacks in slots of one container are one location`() {
        val locations = listOf(here, here.copy(slot = 3), there).byContainer()

        assertEquals(listOf(ContainerLocation("minecraft:hopper", 1, 2, 3, listOf(0, 3)), ContainerLocation("minecraft:hopper", 4, 5, 6, listOf(0))), locations)
    }

    @Test
    fun `a hopper minecart in the same block as a hopper is another location`() {
        val minecart = here.copy(container = "minecraft:hopper_minecart")

        assertEquals(2, listOf(here, minecart).byContainer().size)
    }
}
