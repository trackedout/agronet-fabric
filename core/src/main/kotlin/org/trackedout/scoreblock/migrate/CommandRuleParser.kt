package org.trackedout.scoreblock.migrate

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import org.trackedout.scoreblock.rule.AllOf
import org.trackedout.scoreblock.rule.Comparison
import org.trackedout.scoreblock.rule.Condition
import org.trackedout.scoreblock.rule.Not
import org.trackedout.scoreblock.rule.PlayerSelector
import org.trackedout.scoreblock.rule.RuleAdvancement
import org.trackedout.scoreblock.rule.RuleEvent
import org.trackedout.scoreblock.rule.ScoreComparedWithScore
import org.trackedout.scoreblock.rule.ScoreEffect
import org.trackedout.scoreblock.rule.ScoreIs
import org.trackedout.scoreblock.rule.ScoreOperation
import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.ScoreSource
import org.trackedout.scoreblock.rule.ScoreTarget
import org.trackedout.scoreblock.rule.SelectorSort

/** What a command became */
sealed interface Conversion {
    /** [notes] are what differs from the command, which the person migrating should know */
    data class Converted(val rule: ScoreRule, val notes: List<String>) : Conversion

    data class Unsupported(val reason: String) : Conversion
}

private class CannotConvert(val reason: String) : Exception(reason)

private data class Who(val raw: String, val target: ScoreTarget, val radius: Int?, val holder: String, val selector: PlayerSelector?)

private const val NEAREST_ANYWHERE_RADIUS = ScoreRule.MAX_RADIUS

/**
 * Turns the command of a command block into the rule of a score block, for the commands that only change scores,
 * store an event, say something or grant an advancement, with `execute if|unless score` in front of them.
 * Whatever else a command does, such as `execute as`, is [Conversion.Unsupported] and stays a command block.
 */
object CommandRuleParser {
    private val FAKE_HOLDER = Regex("^[$#][A-Za-z0-9_.+$#-]+$")
    private val RANGE = Regex("^(-?\\d+)?(\\.\\.)?(-?\\d+)?$")
    private val NAMED_COLORS = mapOf(
        "black" to '0', "dark_blue" to '1', "dark_green" to '2', "dark_aqua" to '3', "dark_red" to '4', "dark_purple" to '5',
        "gold" to '6', "gray" to '7', "dark_gray" to '8', "blue" to '9', "green" to 'a', "aqua" to 'b', "red" to 'c',
        "light_purple" to 'd', "yellow" to 'e', "white" to 'f',
    )
    private val FORMATS = mapOf("bold" to 'l', "italic" to 'o', "underlined" to 'n', "strikethrough" to 'm', "obfuscated" to 'k')

    fun convert(command: String): Conversion =
        try {
            parse(tokenize(command.trim().removePrefix("/")))
        } catch (e: CannotConvert) {
            Conversion.Unsupported(e.reason)
        }

    private fun parse(tokens: List<String>): Conversion {
        if (tokens.isEmpty()) {
            throw CannotConvert("the command is empty")
        }
        val notes = mutableListOf<String>()
        val (guards, action) = splitExecute(tokens)
        val rule = when (action.firstOrNull()) {
            "scoreboard" -> scoreboard(action, guards, notes)
            "log-event" -> logEvent(action, guards, notes)
            "tellraw" -> tellraw(action, guards, notes)
            "advancement" -> advancement(action, guards, notes)
            else -> throw CannotConvert("'${action.firstOrNull()}' is not a command a score block can do")
        }
        return Conversion.Converted(rule.copy(track = false), notes + "tracking is off, so what the block changes is not stored in dunga-dunga until you turn it on")
    }

    private fun splitExecute(tokens: List<String>): Pair<List<List<String>>, List<String>> {
        if (tokens.first() != "execute") {
            return emptyList<List<String>>() to tokens
        }
        val guards = mutableListOf<List<String>>()
        var index = 1
        while (index < tokens.size && tokens[index] != "run") {
            val kind = tokens[index]
            if (kind != "if" && kind != "unless") {
                throw CannotConvert("execute $kind is not supported, only if and unless score")
            }
            if (tokens.getOrNull(index + 1) != "score") {
                throw CannotConvert("execute $kind ${tokens.getOrNull(index + 1)} is not supported, only score")
            }
            val comparesScores = tokens.getOrNull(index + 4) != "matches"
            val length = if (comparesScores) 7 else 6
            guards += tokens.subList(index, minOf(index + length, tokens.size))
            index += length
        }
        if (index >= tokens.size) {
            throw CannotConvert("the execute has no run")
        }
        return guards to tokens.subList(index + 1, tokens.size)
    }

    private fun scoreboard(tokens: List<String>, guards: List<List<String>>, notes: MutableList<String>): ScoreRule {
        if (tokens.getOrNull(1) != "players") {
            throw CannotConvert("only scoreboard players is supported")
        }
        val sub = tokens.getOrNull(2) ?: throw CannotConvert("the scoreboard command is not complete")
        val who = who(tokens.getOrNull(3) ?: throw CannotConvert("the scoreboard command has no target"), notes)
        val objective = tokens.getOrNull(4) ?: throw CannotConvert("the scoreboard command has no objective")
        val condition = conditions(guards, who)
        val base = ScoreRule(condition = condition).withTarget(who)
        return when (sub) {
            "add", "remove", "set" -> {
                val amount = tokens.getOrNull(5)?.toIntOrNull() ?: throw CannotConvert("'${tokens.getOrNull(5)}' is not a number")
                base.copy(objective = objective, operation = ScoreOperation.valueOf(sub.uppercase()), amount = amount)
            }
            "reset" -> base.copy(objective = objective, operation = ScoreOperation.RESET)
            "operation" -> base.copy(effects = listOf(operation(tokens, objective, who)))
            else -> throw CannotConvert("scoreboard players $sub is not supported")
        }
    }

    private fun operation(tokens: List<String>, objective: String, who: Who): ScoreEffect {
        val symbol = tokens.getOrNull(5)
        val operation = when (symbol) {
            "=" -> ScoreOperation.COPY
            "+=" -> ScoreOperation.ADD_FROM
            "-=" -> ScoreOperation.REMOVE_FROM
            "*=" -> ScoreOperation.MULTIPLY
            "%=" -> ScoreOperation.MODULO
            else -> throw CannotConvert("the operation '$symbol' is not supported (/= < > >< are not)")
        }
        val sourceHolder = holderOf(tokens.getOrNull(6) ?: throw CannotConvert("the operation has no source"), who)
        val sourceObjective = tokens.getOrNull(7) ?: throw CannotConvert("the operation has no source objective")
        return ScoreEffect(objective, operation, from = ScoreSource(sourceObjective, sourceHolder))
    }

    private fun logEvent(tokens: List<String>, guards: List<List<String>>, notes: MutableList<String>): ScoreRule {
        val name = tokens.getOrNull(1) ?: throw CannotConvert("log-event has no event")
        val count = tokens.getOrNull(2)?.toIntOrNull() ?: 1
        notes += "a command block stores the event for the player '@', so the event is stored for the block and not for each player"
        return ScoreRule(condition = conditions(guards, null), events = listOf(RuleEvent(name, count, perPlayer = false)))
    }

    private fun tellraw(tokens: List<String>, guards: List<List<String>>, notes: MutableList<String>): ScoreRule {
        val who = who(tokens.getOrNull(1) ?: throw CannotConvert("tellraw has no target"), notes)
        val json = tokens.drop(2).joinToString(" ").ifEmpty { throw CannotConvert("tellraw has no message") }
        val message = try {
            legacyText(Json.parseToJsonElement(json), notes)
        } catch (e: CannotConvert) {
            throw e
        } catch (_: Exception) {
            throw CannotConvert("the message is not JSON text")
        }
        return ScoreRule(condition = conditions(guards, who), messages = listOf(message)).withTarget(who)
    }

    private fun advancement(tokens: List<String>, guards: List<List<String>>, notes: MutableList<String>): ScoreRule {
        if (tokens.getOrNull(1) != "grant" || tokens.getOrNull(3) != "only") {
            throw CannotConvert("only advancement grant <player> only <advancement> is supported")
        }
        val who = who(tokens.getOrNull(2) ?: throw CannotConvert("advancement has no target"), notes)
        val id = tokens.getOrNull(4) ?: throw CannotConvert("advancement has no advancement")
        return ScoreRule(condition = conditions(guards, who), advancements = listOf(RuleAdvancement(id, tokens.getOrNull(5)))).withTarget(who)
    }

    private fun ScoreRule.withTarget(who: Who) =
        copy(target = who.target, radius = who.radius ?: radius, holder = who.holder, selector = who.selector)

    // ---- who

    private fun who(raw: String, notes: MutableList<String>): Who {
        if (FAKE_HOLDER.matches(raw)) {
            return Who(raw, ScoreTarget.HOLDER, null, raw, null)
        }
        val kind = raw.take(2)
        val arguments = parseArguments(raw)
        val tag = arguments["tag"]
        val team = arguments["team"]
        val distance = arguments["distance"]?.let { upperBound(it) }
        val limit = arguments["limit"]?.toIntOrNull()
        val unknown = arguments.keys - setOf("tag", "team", "distance", "limit", "sort")
        if (unknown.isNotEmpty()) {
            throw CannotConvert("the selector filters $unknown are not supported")
        }
        val sort = arguments["sort"]?.let { sortOf(it) }
        val hasFilters = tag != null || team != null || limit != null || sort != null
        return when (kind) {
            "@p" -> if (!hasFilters) {
                if (distance == null) notes += "@p has no distance limit, a score block looks $NEAREST_ANYWHERE_RADIUS blocks around"
                Who(raw, ScoreTarget.NEAREST_PLAYER, distance ?: NEAREST_ANYWHERE_RADIUS, "", null)
            } else {
                Who(raw, ScoreTarget.SELECTOR, null, "", selector(arguments, distance, limit ?: 1, sort ?: SelectorSort.NEAREST))
            }
            "@a" -> Who(raw, ScoreTarget.SELECTOR, null, "", selector(arguments, distance, limit, sort ?: SelectorSort.NEAREST))
            "@r" -> Who(raw, ScoreTarget.SELECTOR, null, "", selector(arguments, distance, limit ?: 1, SelectorSort.RANDOM))
            else -> throw CannotConvert("the target '$raw' is not supported, only @p, @a, @r and fake players like \$name")
        }
    }

    private fun selector(arguments: Map<String, String>, distance: Int?, limit: Int?, sort: SelectorSort): PlayerSelector {
        fun positive(key: String) = arguments[key]?.takeIf { !it.startsWith("!") }
        fun negative(key: String) = arguments[key]?.takeIf { it.startsWith("!") }?.removePrefix("!")
        return PlayerSelector(positive("tag"), negative("tag"), positive("team"), negative("team"), distance, limit, sort)
    }

    private fun sortOf(name: String) = when (name) {
        "nearest" -> SelectorSort.NEAREST
        "furthest" -> SelectorSort.FURTHEST
        "random" -> SelectorSort.RANDOM
        else -> throw CannotConvert("the selector sort '$name' is not supported")
    }

    private fun upperBound(range: String): Int {
        val match = Regex("^\\.\\.(\\d+)$").matchEntire(range) ?: throw CannotConvert("the distance '$range' is not supported, only ..N")
        val value = match.groupValues[1].toInt()
        if (value !in 1..ScoreRule.MAX_RADIUS) {
            throw CannotConvert("the distance $value is not between 1 and ${ScoreRule.MAX_RADIUS}")
        }
        return value
    }

    private fun parseArguments(raw: String): Map<String, String> {
        val open = raw.indexOf('[')
        if (open < 0) {
            return emptyMap()
        }
        if (!raw.endsWith("]") || raw.contains('{')) {
            throw CannotConvert("the selector '$raw' is not supported")
        }
        return raw.substring(open + 1, raw.length - 1).split(',').filter { it.isNotBlank() }.associate {
            val parts = it.split('=', limit = 2)
            if (parts.size != 2) throw CannotConvert("the selector filter '$it' is not supported")
            parts[0].trim() to parts[1].trim()
        }
    }

    // ---- conditions

    private fun holderOf(raw: String, credited: Who?): String? = when {
        FAKE_HOLDER.matches(raw) -> raw
        credited != null && raw == credited.raw -> null
        else -> throw CannotConvert("a score of '$raw' is not the player the block credits, so it cannot be a condition")
    }

    private fun conditions(guards: List<List<String>>, credited: Who?): Condition? {
        val parsed = guards.map { guard(it, credited) }
        return when (parsed.size) {
            0 -> null
            1 -> parsed.single()
            else -> AllOf(parsed)
        }
    }

    private fun guard(tokens: List<String>, credited: Who?): Condition {
        val negate = tokens[0] == "unless"
        val holder = holderOf(tokens.getOrNull(2) ?: throw CannotConvert("the condition is not complete"), credited)
        val objective = tokens.getOrNull(3) ?: throw CannotConvert("the condition has no objective")
        val condition = if (tokens.getOrNull(4) == "matches") {
            matches(objective, holder, tokens.getOrNull(5) ?: throw CannotConvert("the condition has no range"))
        } else {
            val op = comparison(tokens.getOrNull(4))
            val otherHolder = holderOf(tokens.getOrNull(5) ?: throw CannotConvert("the condition has no second score"), credited)
            ScoreComparedWithScore(objective, op, ScoreSource(tokens.getOrNull(6) ?: throw CannotConvert("the condition has no second objective"), otherHolder), holder)
        }
        return if (negate) Not(condition) else condition
    }

    private fun comparison(symbol: String?) = when (symbol) {
        "=" -> Comparison.EQUAL
        "<" -> Comparison.LESS
        "<=" -> Comparison.LESS_OR_EQUAL
        ">" -> Comparison.GREATER
        ">=" -> Comparison.GREATER_OR_EQUAL
        else -> throw CannotConvert("the comparison '$symbol' is not supported")
    }

    private fun matches(objective: String, holder: String?, range: String): Condition {
        val match = RANGE.matchEntire(range) ?: throw CannotConvert("the range '$range' is not supported")
        val (low, dots, high) = match.destructured
        return when {
            dots.isEmpty() && low.isNotEmpty() -> ScoreIs(objective, Comparison.EQUAL, low.toInt(), holder)
            low.isNotEmpty() && high.isNotEmpty() -> AllOf(listOf(ScoreIs(objective, Comparison.GREATER_OR_EQUAL, low.toInt(), holder), ScoreIs(objective, Comparison.LESS_OR_EQUAL, high.toInt(), holder)))
            low.isNotEmpty() -> ScoreIs(objective, Comparison.GREATER_OR_EQUAL, low.toInt(), holder)
            high.isNotEmpty() -> ScoreIs(objective, Comparison.LESS_OR_EQUAL, high.toInt(), holder)
            else -> throw CannotConvert("the range '$range' is empty")
        }
    }

    // ---- text

    private fun legacyText(element: JsonElement, notes: MutableList<String>): String = when (element) {
        is JsonPrimitive -> element.contentOrNull.orEmpty().replace("&", "&&")
        is JsonArray -> element.joinToString("") { legacyText(it, notes) }
        is JsonObject -> component(element, notes)
        else -> throw CannotConvert("the message is not text")
    }

    private fun component(obj: JsonObject, notes: MutableList<String>): String {
        val unsupported = obj.keys.firstOrNull { it in setOf("selector", "score", "translate", "nbt", "keybind", "clickEvent", "hoverEvent") }
        if (unsupported != null) {
            throw CannotConvert("the message uses '$unsupported', which a score block message cannot do")
        }
        val text = obj["text"]?.let { legacyText(it, notes) }.orEmpty()
        val color = obj["color"]?.let { (it as? JsonPrimitive)?.contentOrNull }
        val colorCode = color?.let { NAMED_COLORS[it] ?: run { notes += "the color $it is not one of the 16 colors and was left out"; null } }
        val formats = FORMATS.filter { (name, _) -> (obj[name] as? JsonPrimitive)?.booleanOrNull == true }.values
        val styled = colorCode != null || formats.isNotEmpty()
        val prefix = if (styled) "&r" + (colorCode?.let { "&$it" } ?: "") + formats.joinToString("") { "&$it" } else ""
        val extra = (obj["extra"] as? JsonArray)?.let { legacyText(it, notes) }.orEmpty()
        return prefix + text + extra
    }

    // ---- tokens

    /** Splits on spaces, keeping `[...]`, `{...}` and quoted text together */
    fun tokenize(command: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in command) {
            when {
                escaped -> escaped = false
                char == '\\' && quoted -> escaped = true
                char == '"' -> quoted = !quoted
                !quoted && (char == '[' || char == '{') -> depth++
                !quoted && (char == ']' || char == '}') -> depth--
                char == ' ' && depth == 0 && !quoted -> {
                    if (current.isNotEmpty()) tokens += current.toString()
                    current.clear()
                    continue
                }
            }
            current.append(char)
        }
        if (current.isNotEmpty()) tokens += current.toString()
        return tokens
    }
}
