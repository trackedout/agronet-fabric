package org.trackedout.scoreblock.rule

/** What the names in a rule may look like */
object RuleNames {
    const val MAX_NAME_LENGTH = 64
    private val OBJECTIVE_NAME = Regex("^[A-Za-z0-9_.+-]{1,$MAX_NAME_LENGTH}$")
    private val HOLDER_NAME = Regex("^[A-Za-z0-9_.+$-]{1,$MAX_NAME_LENGTH}$")

    fun objectiveProblem(name: String): String? =
        if (OBJECTIVE_NAME.matches(name)) null else "The objective must be 1 to $MAX_NAME_LENGTH letters, digits, or . _ + -"

    fun eventProblem(name: String): String? =
        if (OBJECTIVE_NAME.matches(name)) null else "The event must be 1 to $MAX_NAME_LENGTH letters, digits, or . _ + -"

    fun holderProblem(name: String): String? =
        if (HOLDER_NAME.matches(name)) null else "The holder must be 1 to $MAX_NAME_LENGTH letters, digits, or $ . _ + -"
}
