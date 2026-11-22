package org.trackedout.cards

import com.mojang.brigadier.StringReader
import net.minecraft.command.EntitySelectorReader
import net.minecraft.server.command.ServerCommandSource
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Identifier
import org.slf4j.LoggerFactory

/** Hands a dispatch table entry (`card-played <slug>`, `add-item <item> <count>`) to Agronet. */
fun interface AgronetActionHandler {
    fun handle(source: ServerCommandSource, holder: ServerPlayerEntity, action: AgronetAction)
}

/**
 * Runs [CardOp]s against a live server with the semantics of the equivalent mcfunction:
 * the holder (`@p[tag=do2.received_shulker]`) is resolved relative to the command source,
 * steps that need it are skipped without one, and a failing step never stops the rest.
 */
class CardOpExecutor(private val actionHandler: AgronetActionHandler) {
    private val logger = LoggerFactory.getLogger("Agronet")

    fun execute(source: ServerCommandSource, ops: List<CardOp>) {
        val holder = findHolder(source)
        val holderSource = holder?.let { source.withEntity(it).withSilent().withMaxLevel(2) }
        val run = Run(source, holder, holderSource)
        ops.forEach { op ->
            try {
                run.apply(op)
            } catch (e: Exception) {
                logger.error("Card step $op failed: ${e.message}", e)
            }
        }
    }

    private fun findHolder(source: ServerCommandSource): ServerPlayerEntity? =
        HOLDER_SELECTOR.getPlayers(source.withLevel(2)).firstOrNull()

    private inner class Run(
        val source: ServerCommandSource,
        val holder: ServerPlayerEntity?,
        val holderSource: ServerCommandSource?,
    ) {
        private val scoreboard = source.server.scoreboard

        fun apply(op: CardOp) {
            when (op) {
                is CardOp.Log -> sendLog(op)
                is CardOp.ScoreChange -> if (!op.needsHolder || holder != null) changeScore(op)
                is CardOp.ScoreAddFrom -> if (!op.needsHolder || holder != null) addFromScore(op)
                is CardOp.RunFunctionAsHolder -> holderSource?.let { runFunction(op.functionId, it) }
                is CardOp.AgronetDispatch -> dispatch(op)
            }
        }

        // Sets the dispatch score like the function does, then runs the table entry directly
        // instead of calling the dispatch function, which only maps the score to this action
        private fun dispatch(op: CardOp.AgronetDispatch) {
            changeScore(op.lower().first() as CardOp.ScoreChange)
            val action = CardDispatch.action(op.family, op.id) ?: return
            if (holder != null && holderSource != null) {
                actionHandler.handle(holderSource, holder, action)
            }
        }

        private fun sendLog(op: CardOp.Log) {
            val level = op.level
            val message = Text.Serializer.fromJson(op.tellrawJson) ?: return
            val objective = scoreboard.getNullableObjective(LOG_OBJECTIVE) ?: return
            source.server.playerManager.playerList
                .filter { scoreboard.playerHasObjective(it.entityName, objective) }
                .filter { scoreboard.getPlayerScore(it.entityName, objective).score >= level }
                .forEach { it.sendMessage(message) }
        }

        private fun changeScore(op: CardOp.ScoreChange) {
            val score = score(op.target, op.objective) ?: return
            when (op.mode) {
                ScoreMode.ADD -> score.incrementScore(op.value)
                ScoreMode.SET -> score.score = op.value
            }
        }

        private fun addFromScore(op: CardOp.ScoreAddFrom) {
            val source = score(op.source, op.sourceObjective) ?: return
            val target = score(op.target, op.objective) ?: return
            target.score += source.score
        }

        private fun score(target: ScoreTarget, objectiveName: String) =
            scoreboard.getNullableObjective(objectiveName)?.let { objective ->
                scoreboard.getPlayerScore(holderName(target), objective)
            } ?: run {
                logger.warn("Scoreboard objective $objectiveName does not exist")
                null
            }

        private fun holderName(target: ScoreTarget) = when (target) {
            ScoreTarget.DUNGEON -> DUNGEON_HOLDER
            ScoreTarget.HOLDER -> holder!!.entityName
        }

        private fun runFunction(functionId: String, functionSource: ServerCommandSource) {
            val manager = source.server.commandFunctionManager
            val function = manager.getFunction(Identifier(functionId)).orElse(null)
            if (function == null) {
                logger.warn("Function $functionId does not exist")
                return
            }
            manager.execute(function, functionSource)
        }
    }

    companion object {
        const val DUNGEON_HOLDER = "\$dungeon"
        private const val LOG_OBJECTIVE = "do2.logs.cards"
        private val HOLDER_SELECTOR = EntitySelectorReader(StringReader("@p[tag=do2.received_shulker]"), true).read()
    }
}
