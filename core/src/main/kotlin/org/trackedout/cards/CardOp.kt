package org.trackedout.cards

enum class ScoreTarget { HOLDER, DUNGEON }

enum class ScoreMode { ADD, SET }

/**
 * One step of a Brilliance card function, reduced to what it does. The holder is
 * `@p[tag=do2.received_shulker]`: a step that needs the holder is skipped when no
 * such player exists, exactly like `execute as <holder> run ...` is.
 */
sealed interface CardOp {
    /** `execute as @a[scores={do2.logs.cards=<level>..}] run tellraw @s <json>` */
    data class Log(val level: Int, val tellrawJson: String) : CardOp

    /** `scoreboard players add|set <target> <objective> <value>` */
    data class ScoreChange private constructor(
        val mode: ScoreMode,
        val target: ScoreTarget,
        val objective: String,
        val value: Int,
        val needsHolder: Boolean,
    ) : CardOp {
        companion object {
            fun of(mode: ScoreMode, target: ScoreTarget, objective: String, value: Int, asHolder: Boolean = false) =
                ScoreChange(mode, target, objective, value, asHolder || target == ScoreTarget.HOLDER)
        }
    }

    /** `scoreboard players operation <target> <objective> += <source> <sourceObjective>` */
    data class ScoreAddFrom private constructor(
        val target: ScoreTarget,
        val objective: String,
        val source: ScoreTarget,
        val sourceObjective: String,
        val needsHolder: Boolean,
    ) : CardOp {
        companion object {
            fun of(target: ScoreTarget, objective: String, source: ScoreTarget, sourceObjective: String, asHolder: Boolean = false) =
                ScoreAddFrom(
                    target, objective, source, sourceObjective,
                    asHolder || target == ScoreTarget.HOLDER || source == ScoreTarget.HOLDER,
                )
        }
    }

    /** `execute as <holder> run function <id>` */
    data class RunFunctionAsHolder(val functionId: String) : CardOp

    /**
     * `scoreboard players set $dungeon do2.agronet.<family> <id>` followed by
     * `execute as <holder> run function do2:external/agronet/<family>`
     */
    data class AgronetDispatch(val family: AgronetFamily, val id: Int) : CardOp {
        fun lower(): List<CardOp> = listOf(
            ScoreChange.of(ScoreMode.SET, ScoreTarget.DUNGEON, family.scoreObjective, id),
            RunFunctionAsHolder(family.dispatchFunction),
        )
    }
}

fun List<CardOp>.lowered(): List<CardOp> =
    flatMap { if (it is CardOp.AgronetDispatch) it.lower() else listOf(it) }
