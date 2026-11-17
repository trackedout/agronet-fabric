package org.trackedout.rewrite

/** What the rewriter decided for one command string. */
sealed interface RewriteOutcome {
    /** Nothing in the command refers to a function we care about. */
    data object NoMatch : RewriteOutcome

    data class Rewrite(val newCommand: String, val rule: RewriteRule) : RewriteOutcome

    /** A rule matched but the form cannot be rewritten safely; [reason] says why. */
    data class Skipped(val reason: String, val rule: RewriteRule) : RewriteOutcome

    /** The command calls a `do2:cards/` function that no rule covers. */
    data class UnmatchedCardCall(val functionIds: List<String>) : RewriteOutcome
}

/**
 * Rewrites function calls in a command block command. Understands an optional leading `/`,
 * `function <id>` and `execute ... run function <id>` (only the trailing function part is
 * replaced). `schedule function` is skipped, everything else is left untouched.
 */
class CommandRewriter(rules: List<RewriteRule>) {
    private val rulesByFunction = rules.associateBy { it.function }

    fun rewrite(command: String): RewriteOutcome {
        val trimmed = command.trim()
        val slash = if (trimmed.startsWith("/")) "/" else ""
        val body = trimmed.removePrefix("/").trim()

        scheduledFunction(body)?.let { id ->
            rulesByFunction[id]?.let { return RewriteOutcome.Skipped(REASON_SCHEDULE, it) }
        }

        val call = FUNCTION_CALL.matchEntire(body)
        val rule = call?.let { rulesByFunction[it.groups["id"]!!.value] }
        if (call == null || rule == null) {
            return unmatchedOrNoMatch(body)
        }

        val head = call.groups["head"]!!.value
        if (STORE_IN_EXECUTE.containsMatchIn(head)) {
            return RewriteOutcome.Skipped(REASON_STORE, rule)
        }
        return RewriteOutcome.Rewrite("$slash$head${rule.command}", rule)
    }

    private fun scheduledFunction(body: String): String? =
        SCHEDULE_FUNCTION.find(body)?.groups?.get("id")?.value

    private fun unmatchedOrNoMatch(body: String): RewriteOutcome {
        val ids = CARD_FUNCTION_ID.findAll(body).map { it.value }.toList()
        return if (ids.isEmpty()) RewriteOutcome.NoMatch else RewriteOutcome.UnmatchedCardCall(ids)
    }

    companion object {
        const val REASON_SCHEDULE = "schedule function is not rewritten"
        const val REASON_STORE = "execute store would capture the function result"

        private val FUNCTION_CALL = Regex("""^(?<head>(?:execute\s.*?\brun\s+)?)function\s+(?<id>\S+)$""")
        private val SCHEDULE_FUNCTION = Regex("""\bschedule\s+function\s+(?<id>\S+)""")
        private val STORE_IN_EXECUTE = Regex("""\bstore\s+(result|success)\b""")
        private val CARD_FUNCTION_ID = Regex("""do2:cards/[A-Za-z0-9_/.\-]+""")
    }
}
