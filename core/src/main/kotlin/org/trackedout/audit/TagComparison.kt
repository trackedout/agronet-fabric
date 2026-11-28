package org.trackedout.audit

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

@Serializable
data class FieldDifference(val path: String, val expected: String, val actual: String?)

/**
 * Compares the item tag a card should have with the tag of a stack in the world.
 *
 * The same value is written in different ways: the catalog keeps `1b` for a byte where the world's NBT
 * has the number 1, a hex colour is upper or lower case, and a text component is a JSON string whose keys
 * may come in any order. Both sides are normalised first. Keys that only the stack has are ignored,
 * for example `RepairCost`, because only what the card defines decides whether it is the card.
 */
object TagComparison {
    private val json = Json
    private val suffixedNumber = Regex("^-?\\d+[bBsSlL]?$")
    private val hexColour = Regex("^#[0-9a-fA-F]{6}$")

    fun differences(expected: JsonObject, actual: JsonObject?): List<FieldDifference> =
        differencesIn(expected, actual ?: JsonObject(emptyMap()), path = "")

    private fun differencesIn(expected: JsonObject, actual: JsonObject, path: String): List<FieldDifference> =
        expected.flatMap { (key, expectedValue) ->
            val keyPath = if (path.isEmpty()) key else "$path.$key"
            differencesOfValue(normalise(expectedValue), actual[key]?.let(::normalise), keyPath)
        }

    private fun differencesOfValue(expected: JsonElement, actual: JsonElement?, path: String): List<FieldDifference> =
        when {
            actual == null -> listOf(FieldDifference(path, expected.toString(), null))
            expected is JsonObject && actual is JsonObject -> differencesIn(expected, actual, path)
            expected == actual -> emptyList()
            else -> listOf(FieldDifference(path, expected.toString(), actual.toString()))
        }

    private fun normalise(element: JsonElement): JsonElement =
        when (element) {
            is JsonObject -> JsonObject(element.mapValues { normalise(it.value) })
            is JsonArray -> JsonArray(element.map(::normalise))
            is JsonNull -> element
            is JsonPrimitive -> normalisePrimitive(element)
        }

    private fun normalisePrimitive(primitive: JsonPrimitive): JsonElement {
        if (!primitive.isString) {
            return primitive.longOrNull?.let(::JsonPrimitive) ?: primitive
        }
        val text = primitive.content
        return when {
            suffixedNumber.matches(text) -> JsonPrimitive(text.trimEnd('b', 'B', 's', 'S', 'l', 'L').toLong())
            hexColour.matches(text) -> JsonPrimitive(text.lowercase())
            text.startsWith("{") -> parseTextComponent(text) ?: primitive
            else -> primitive
        }
    }

    // A text component such as the item name is stored as a JSON string
    private fun parseTextComponent(text: String): JsonElement? =
        try {
            normalise(json.parseToJsonElement(text))
        } catch (e: IllegalArgumentException) {
            null
        }
}
