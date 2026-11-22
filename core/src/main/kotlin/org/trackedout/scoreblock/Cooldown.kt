package org.trackedout.scoreblock

/** Lets a score block fire at most once every few ticks */
class Cooldown {
    private var lastUsedAtTick: Long? = null

    /** Returns true and starts the cooldown when [cooldownTicks] have passed since the last use */
    fun tryUse(nowTick: Long, cooldownTicks: Int): Boolean {
        val last = lastUsedAtTick
        if (last != null && nowTick - last < cooldownTicks) {
            return false
        }
        lastUsedAtTick = nowTick
        return true
    }

    /** Starts the cooldown whether or not it was over */
    fun force(nowTick: Long) {
        lastUsedAtTick = nowTick
    }
}
