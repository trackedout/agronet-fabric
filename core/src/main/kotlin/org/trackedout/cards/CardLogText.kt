package org.trackedout.cards

/** Builds the chat log line the Brilliance card functions send (`brilliance.py`: card_log). */
object CardLogText {
    const val TOME_LABEL = "❄☠ Victory Tome ☠❄"
    const val LOG_CHANNEL = "cards"
    const val LEVEL_DEFAULT = 1
    const val LEVEL_PLAY = 2

    private const val CHAT_PREFIX = "§f[§9B§r]: "
    private val NAME_DECORATION = Regex("^[^0-9A-Za-z]+|[^0-9A-Za-z']+$")

    /** "✧ Sprint ✧" -> "Sprint" */
    fun label(card: CatalogCard): String = card.name.replace(NAME_DECORATION, "").trim()

    fun tellraw(verb: String, labelText: String, itemSnbt: String): String {
        val prefix = component("text" to "$CHAT_PREFIX$verb: (")
        val labelWithHover = "{${pair("text", labelText)},\"hoverEvent\":{\"action\":\"show_item\",${pair("value", itemSnbt)}}}"
        return "[\"\",$prefix,$labelWithHover,${component("text" to ")")}]"
    }

    private fun component(entry: Pair<String, String>) = "{${pair(entry.first, entry.second)}}"

    private fun pair(key: String, value: String) = "\"$key\":\"${escape(value)}\""

    // Matches Python's json.dumps(ensure_ascii=False)
    private fun escape(value: String): String = buildString {
        value.forEach { char ->
            when {
                char == '"' -> append("\\\"")
                char == '\\' -> append("\\\\")
                char == '\n' -> append("\\n")
                char == '\r' -> append("\\r")
                char == '\t' -> append("\\t")
                char == '\b' -> append("\\b")
                char == '\u000C' -> append("\\f")
                char < ' ' -> append("\\u%04x".format(char.code))
                else -> append(char)
            }
        }
    }
}
