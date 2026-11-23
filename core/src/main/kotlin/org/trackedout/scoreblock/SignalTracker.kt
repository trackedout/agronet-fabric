package org.trackedout.scoreblock

import org.trackedout.scoreblock.rule.ScoreRule
import org.trackedout.scoreblock.rule.Trigger

/** What a block does about a signal: fire now, and look at its signal again after some ticks */
data class SignalAction(val fire: Boolean = false, val checkAfterTicks: Int? = null) {
    companion object {
        val NOTHING = SignalAction()
    }
}

/**
 * Decides when a block fires from the redstone signal it gets, for the rule's [Trigger] and minimum pulse. One tracker
 * belongs to one block. The block tells it about every change of the signal and about the checks it asked for.
 */
class SignalTracker {
    private var poweredSince: Long? = null
    private var pulseHandled = false

    fun onSignal(rule: ScoreRule, powered: Boolean, tick: Long): SignalAction =
        if (powered) rise(rule, tick) else fall(rule, tick)

    /** The check that [SignalAction.checkAfterTicks] asked for. [powered] is the signal now. */
    fun onCheck(rule: ScoreRule, powered: Boolean, tick: Long): SignalAction {
        if (!powered) {
            return SignalAction.NOTHING
        }
        val since = poweredSince ?: tick.also { poweredSince = it }
        val waited = tick - since
        if (waited < rule.minPulseTicks) {
            return SignalAction(checkAfterTicks = (rule.minPulseTicks - waited).toInt())
        }
        return when (rule.trigger) {
            Trigger.WHILE_POWERED -> SignalAction(fire = true, checkAfterTicks = 1)
            Trigger.RISING, Trigger.BOTH -> if (pulseHandled) SignalAction.NOTHING else handled(SignalAction(fire = true))
            Trigger.FALLING -> SignalAction.NOTHING
        }
    }

    private fun rise(rule: ScoreRule, tick: Long): SignalAction {
        poweredSince = tick
        pulseHandled = false
        val immediate = rule.minPulseTicks == 0
        return when (rule.trigger) {
            Trigger.FALLING -> SignalAction.NOTHING
            Trigger.RISING, Trigger.BOTH ->
                if (immediate) handled(SignalAction(fire = true)) else SignalAction(checkAfterTicks = rule.minPulseTicks)
            Trigger.WHILE_POWERED ->
                if (immediate) SignalAction(fire = true, checkAfterTicks = 1) else SignalAction(checkAfterTicks = rule.minPulseTicks)
        }
    }

    private fun fall(rule: ScoreRule, tick: Long): SignalAction {
        val since = poweredSince
        poweredSince = null
        val firesOnFall = rule.trigger == Trigger.FALLING || rule.trigger == Trigger.BOTH
        // A block that was loaded with its signal already on does not know since when, and gives it the benefit of the doubt
        val longEnough = since == null || tick - since >= rule.minPulseTicks
        return if (firesOnFall && longEnough) SignalAction(fire = true) else SignalAction.NOTHING
    }

    private fun handled(action: SignalAction): SignalAction {
        pulseHandled = true
        return action
    }
}
