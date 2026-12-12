package org.trackedout.scoreblock.rule

import kotlin.math.abs

/**
 * Shell-like brace expansion for objective names: `hh.{total,run}.points` is `hh.total.points` and `hh.run.points`.
 * Groups can be nested (`a.{b,c.{d,e}}`), repeated (`{a,b}.{x,y}`) and numeric (`day.{1..3}`). A brace that does not
 * form a group stays as it is, so the name is refused later as an invalid objective.
 */
object BraceExpansion {
    const val MAX_RESULTS = 200

    /** [names] are the distinct expansions in order. When [problem] is set, [names] is just the pattern. */
    data class Expansion(val names: List<String>, val problem: String? = null)

    private class TooManyResults : RuntimeException()

    private val NUMERIC_RANGE = Regex("^(-?\\d+)\\.\\.(-?\\d+)$")

    fun expand(pattern: String): Expansion =
        try {
            Expansion(expandText(pattern).distinct())
        } catch (e: TooManyResults) {
            Expansion(listOf(pattern), "The pattern makes more than $MAX_RESULTS names")
        }

    private fun expandText(text: String): List<String> {
        val group = findGroup(text) ?: return listOf(text)
        val prefix = text.substring(0, group.first)
        val body = text.substring(group.first + 1, group.last)
        val suffix = text.substring(group.last + 1)
        return cross(listOf(prefix), cross(alternatives(body), expandText(suffix)))
    }

    private fun alternatives(body: String): List<String> {
        val parts = splitAtTopLevelCommas(body)
        if (parts.size > 1) {
            return limited(parts.flatMap(::expandText))
        }
        return numericRange(body) ?: expandText(body).map { "{$it}" }
    }

    /** The first pair of braces that match each other */
    private fun findGroup(text: String): IntRange? {
        var open = text.indexOf('{')
        while (open >= 0) {
            val close = matchingClose(text, open)
            if (close != null) {
                return open..close
            }
            open = text.indexOf('{', open + 1)
        }
        return null
    }

    private fun matchingClose(text: String, open: Int): Int? {
        var depth = 0
        for (index in open until text.length) {
            when (text[index]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return index
            }
        }
        return null
    }

    private fun splitAtTopLevelCommas(body: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        body.forEachIndexed { index, char ->
            when {
                char == '{' -> depth++
                char == '}' -> depth--
                char == ',' && depth == 0 -> {
                    parts += body.substring(start, index)
                    start = index + 1
                }
            }
        }
        return parts + body.substring(start)
    }

    private fun numericRange(body: String): List<String>? {
        val match = NUMERIC_RANGE.matchEntire(body) ?: return null
        val from = match.groupValues[1].toLongOrNull() ?: throw TooManyResults()
        val to = match.groupValues[2].toLongOrNull() ?: throw TooManyResults()
        if (abs(to - from) >= MAX_RESULTS) {
            throw TooManyResults()
        }
        val numbers = if (from <= to) from..to else from downTo to
        return numbers.map { it.toString() }
    }

    private fun cross(heads: List<String>, tails: List<String>): List<String> {
        if (heads.size.toLong() * tails.size > MAX_RESULTS) {
            throw TooManyResults()
        }
        return heads.flatMap { head -> tails.map { head + it } }
    }

    private fun limited(names: List<String>): List<String> = if (names.size > MAX_RESULTS) throw TooManyResults() else names
}
