package org.trackedout.audit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CardAuditFindingsTest {
    private val here = StackLocation("minecraft:hopper", 1, 2, 3, 0)
    private val there = StackLocation("minecraft:hopper", 4, 5, 6, 0)
    private val colour = listOf(FieldDifference("NameFormat.color", "\"#80c71f\"", "\"#3c44aa\""), FieldDifference("display.Name.color", "\"#80c71f\"", "\"#3c44aa\""))
    private val tracked = listOf(FieldDifference("tracked", "0", null))

    private fun result(vararg mismatches: CardMismatch) = CardAuditResult(10, 5, emptyList(), mismatches.toList(), emptyList(), emptyMap())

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
}
