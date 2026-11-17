package org.trackedout.cards

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Renders the item SNBT shown in card log hovers, matching the Brilliance
 * generators (`brilliance.py`: card_item_snbt / victory_tome_item) exactly.
 */
object Snbt {
    private val BYTE_VALUE = Regex("-?\\d+b")

    fun cardItem(card: CatalogCard): String =
        "{id:${singleQuoted(card.id)}, Count:1, tag:${value(card.tag)}}"

    fun victoryTomeItem(count: Int): String {
        val tomeText = "{\"bold\":false,\"italic\":true,\"text\":\"${CardLogText.TOME_LABEL}\"}"
        return "{id:\"minecraft:iron_nugget\",tag:{NameFormat:{italic:1,bold:0," +
            "OriginalName:'$tomeText',ModifiedName:'$tomeText'},CustomRoleplayData:1b,CustomModelData:6," +
            "display:{Name:'$tomeText'}},Count:${count}b}"
    }

    private fun singleQuoted(value: String): String =
        "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"

    private fun value(element: JsonElement): String = when (element) {
        is JsonObject -> element.entries.joinToString(",", "{", "}") { (key, child) -> "$key:${value(child)}" }
        is JsonPrimitive -> primitive(element)
        else -> error("Unhandled SNBT value: $element")
    }

    private fun primitive(element: JsonPrimitive): String {
        if (!element.isString) {
            return when (element.content) {
                "true" -> "1b"
                "false" -> "0b"
                else -> element.content
            }
        }
        val text = element.content
        return when {
            BYTE_VALUE.matches(text) -> text
            text.startsWith("{") -> singleQuoted(text)
            else -> "\"$text\""
        }
    }
}
