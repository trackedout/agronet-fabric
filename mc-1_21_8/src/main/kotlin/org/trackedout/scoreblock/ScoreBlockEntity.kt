package org.trackedout.scoreblock

import net.minecraft.block.BlockState
import net.minecraft.block.entity.BlockEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.storage.ReadView
import net.minecraft.storage.WriteView
import net.minecraft.util.math.BlockPos
import org.slf4j.LoggerFactory
import org.trackedout.scoreblock.net.OverviewStatus
import org.trackedout.scoreblock.rule.ScoreRule

private const val RULE_KEY = "rule"
private val logger = LoggerFactory.getLogger("Agronet")

/** Holds the [ScoreRule] of a score block. The rule is stored as JSON, see [ScoreRule]. */
class ScoreBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ScoreBlocks.entityType, pos, state) {
    var rule: ScoreRule? = null
        set(value) {
            field = value
            unreadableRule = null
            markDirty()
        }

    // What the block holds that this Agronet cannot read, such as a rule from a newer one. It is written back unchanged.
    private var unreadableRule: String? = null

    private val cooldown = Cooldown()
    private val signal = SignalTracker()

    /** Replaces the rule and makes sure a tracked objective is synced */
    fun configure(newRule: ScoreRule) {
        rule = newRule
        newRule.resolvedEffects().filter { it.track && it.objective.isNotEmpty() }.forEach { ScoreBlockRuntime.tracked?.add(it.objective, "set on $pos") }
    }

    override fun readData(view: ReadView) {
        super.readData(view)
        val json = view.getOptionalString(RULE_KEY).orElse(null)
        val parsed = json?.let { ScoreRule.fromJson(it) }
        rule = parsed
        if (json != null && parsed == null) {
            logger.warn("The score block at $pos has a rule this Agronet cannot read, it keeps it as it is: $json")
            unreadableRule = json
        }
        parsed?.problem()?.let { logger.warn("The score block at $pos has a rule that does not work: $it") }
    }

    override fun writeData(view: WriteView) {
        super.writeData(view)
        val json = rule?.toJson() ?: unreadableRule
        json?.let { view.putString(RULE_KEY, it) }
    }

    fun isPowered(): Boolean = cachedState.get(ScoreBlock.POWERED)

    fun status(): OverviewStatus = when {
        rule == null -> OverviewStatus.NO_RULE
        rule?.problem() != null -> OverviewStatus.INVALID
        else -> OverviewStatus.OK
    }

    /** The signal turned on or off. The rule's trigger decides whether that fires the block. */
    fun onSignal(world: ServerWorld, powered: Boolean) {
        val rule = rule
        if (rule == null) {
            // Reports that there is no rule to the people who watch the block
            if (powered) fire(world)
            return
        }
        act(world, signal.onSignal(rule, powered, world.time))
    }

    /** The check that the block asked for after a signal */
    fun onCheck(world: ServerWorld, powered: Boolean) {
        val rule = rule ?: return
        act(world, signal.onCheck(rule, powered, world.time))
    }

    private fun act(world: ServerWorld, action: SignalAction) {
        if (action.fire) {
            fire(world)
        }
        action.checkAfterTicks?.let { world.scheduleBlockTick(pos, cachedState.block, it) }
    }

    /**
     * Fires the block and tells the people who watch it what happened. A test ignores the cooldowns and `once`, and
     * does not use them up.
     */
    fun fire(world: ServerWorld, asTest: Boolean = false): FireReport {
        val report = attemptFire(world, asTest)
        ScoreBlockDebug.fired(world, pos, report)
        return report
    }

    private fun attemptFire(world: ServerWorld, asTest: Boolean): FireReport {
        val rule = rule ?: return FireReport(false, "it has no rule yet")
        val engine = ScoreBlockRuntime.engine
        if (engine == null) {
            logger.warn("Score block at $pos fired before the server finished starting, ignoring it")
            return FireReport(false, "the server has not finished starting")
        }
        if (asTest) {
            cooldown.force(world.time)
        } else if (!cooldown.tryUse(world.time, rule.cooldownTicks)) {
            return FireReport(false, "it is cooling down (${rule.cooldownTicks} ticks)")
        }

        val center = pos.toCenterPos()
        val request = FireRequest(blockKey(world), world.time, if (asTest) FireMode.TEST else FireMode.NORMAL, center.x, center.y, center.z)
        val result = engine.fire(rule, request) { radius -> playersByDistance(world, radius) }
        val ignoredBecause = result.ignoredBecause ?: return FireReport(true, "${rule.summary()} -> ${result.describe()}${result.notes.joinToString(prefix = " (", postfix = ")").takeIf { result.notes.isNotEmpty() }.orEmpty()}")
        return FireReport(false, ignoredBecause)
    }

    private fun blockKey(world: ServerWorld) = "${world.registryKey.value}@${pos.x},${pos.y},${pos.z}"

    /** The online players within [radius] blocks, or all of them when it is null, nearest first */
    private fun playersByDistance(world: ServerWorld, radius: Int?): List<String> {
        val center = pos.toCenterPos()
        val candidates = if (radius == null) world.server.playerManager.playerList else world.players
        return candidates
            .map { it to if (it.world == world) it.squaredDistanceTo(center) else Double.MAX_VALUE }
            .filter { (_, distance) -> radius == null || distance <= radius.toDouble() * radius }
            .sortedBy { (_, distance) -> distance }
            .map { (player, _) -> player.nameForScoreboard }
    }
}
