package org.trackedout.scoreblock

import net.minecraft.block.BlockState
import net.minecraft.block.entity.BlockEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.storage.ReadView
import net.minecraft.storage.WriteView
import net.minecraft.util.math.BlockPos
import org.slf4j.LoggerFactory

private const val RULE_KEY = "rule"
private val logger = LoggerFactory.getLogger("Agronet")

/** Holds the [ScoreRule] of a score block. The rule is stored as JSON, see [ScoreRule]. */
class ScoreBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ScoreBlocks.entityType, pos, state) {
    var rule: ScoreRule? = null
        set(value) {
            field = value
            markDirty()
        }

    private val cooldown = Cooldown()

    /** Replaces the rule and makes sure a tracked objective is synced */
    fun configure(newRule: ScoreRule) {
        rule = newRule
        if (newRule.track && newRule.objective.isNotEmpty()) {
            ScoreBlockRuntime.tracked?.add(newRule.objective)
        }
    }

    override fun readData(view: ReadView) {
        super.readData(view)
        rule = view.getOptionalString(RULE_KEY).map { ScoreRule.fromJson(it) }.orElse(null)
    }

    override fun writeData(view: WriteView) {
        super.writeData(view)
        rule?.let { view.putString(RULE_KEY, it.toJson()) }
    }

    /** Fires the block and tells the people who watch it what happened. [ignoreCooldown] is for testing. */
    fun fire(world: ServerWorld, ignoreCooldown: Boolean = false): FireReport {
        val report = attemptFire(world, ignoreCooldown)
        ScoreBlockDebug.fired(world, pos, report)
        return report
    }

    private fun attemptFire(world: ServerWorld, ignoreCooldown: Boolean): FireReport {
        val rule = rule ?: return FireReport(false, "it has no rule yet")
        val engine = ScoreBlockRuntime.engine
        if (engine == null) {
            logger.warn("Score block at $pos fired before the server finished starting, ignoring it")
            return FireReport(false, "the server has not finished starting")
        }
        if (ignoreCooldown) {
            cooldown.force(world.time)
        } else if (!cooldown.tryUse(world.time, rule.cooldownTicks)) {
            return FireReport(false, "it is cooling down (${rule.cooldownTicks} ticks)")
        }

        val result = engine.fire(rule) { namesOfPlayersWithin(world, rule.radius) }
        val ignoredBecause = result.ignoredBecause ?: return FireReport(true, "${rule.summary()} -> ${result.scores}")
        return FireReport(false, ignoredBecause)
    }

    private fun namesOfPlayersWithin(world: ServerWorld, radius: Int): List<String> {
        val center = pos.toCenterPos()
        return world.players.filter { it.squaredDistanceTo(center) <= radius.toDouble() * radius }.map { it.nameForScoreboard }
    }
}
