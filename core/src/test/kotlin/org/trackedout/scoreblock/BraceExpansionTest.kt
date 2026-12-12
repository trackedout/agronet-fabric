package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.trackedout.scoreblock.rule.BraceExpansion

class BraceExpansionTest {
    private fun names(pattern: String) = BraceExpansion.expand(pattern).names

    @Test
    fun `a name without braces stays as it is`() {
        assertEquals(listOf("hh.served"), names("hh.served"))
    }

    @Test
    fun `alternatives in braces make one name each`() {
        assertEquals(listOf("hh.total.points", "hh.run.points"), names("hh.{total,run}.points"))
    }

    @Test
    fun `several groups make every combination, the left one changing slowest`() {
        assertEquals(listOf("a.x", "a.y", "b.x", "b.y"), names("{a,b}.{x,y}"))
    }

    @Test
    fun `groups can be nested`() {
        assertEquals(listOf("a", "b.d", "b.e"), names("{a,b.{d,e}}"))
    }

    @Test
    fun `a numeric range counts up or down`() {
        assertEquals(listOf("day.1", "day.2", "day.3"), names("day.{1..3}"))
        assertEquals(listOf("day.3", "day.2", "day.1"), names("day.{3..1}"))
    }

    @Test
    fun `a group with one alternative stays literal like in a shell`() {
        assertEquals(listOf("a.{b}"), names("a.{b}"))
    }

    @Test
    fun `braces without a partner stay literal`() {
        assertEquals(listOf("a.{b"), names("a.{b"))
        assertEquals(listOf("a{.x", "a{.y"), names("a{.{x,y}"))
    }

    @Test
    fun `duplicates are listed once`() {
        assertEquals(listOf("a", "b"), names("{a,b,a}"))
    }

    @Test
    fun `a pattern that makes too many names is refused`() {
        val result = BraceExpansion.expand("{1..20}.{1..20}")

        assertEquals(listOf("{1..20}.{1..20}"), result.names)
        assertEquals("The pattern makes more than 200 names", result.problem)
    }

    @Test
    fun `a valid pattern has no problem`() {
        assertNull(BraceExpansion.expand("a.{b,c}").problem)
    }
}
