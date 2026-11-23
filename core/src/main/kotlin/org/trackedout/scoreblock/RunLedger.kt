package org.trackedout.scoreblock

import org.trackedout.RunContext

/**
 * Remembers what score blocks did in this run, for `once` and the `fired` condition. It lives with the run and not in
 * the block, so a snapshot of a world never carries a stale "already fired", and a new run starts clean.
 * A server without runs, such as a sandbox, keeps it until it restarts or [clear] is called.
 */
class RunLedger(private val currentRunId: () -> String = { RunContext.runId }) {
    private var run = currentRunId()
    private val firedBlocks = mutableSetOf<String>()
    private val firedPlayers = mutableSetOf<Pair<String, String>>()
    private val lastCredit = mutableMapOf<Pair<String, String>, Long>()

    @Synchronized
    fun blockFired(blockKey: String): Boolean {
        startNewRunIfChanged()
        return blockKey in firedBlocks
    }

    @Synchronized
    fun playerFired(blockKey: String, player: String): Boolean {
        startNewRunIfChanged()
        return (blockKey to player) in firedPlayers
    }

    /** The tick at which the block last credited [player], null when it has not in this run */
    @Synchronized
    fun lastCreditTick(blockKey: String, player: String): Long? {
        startNewRunIfChanged()
        return lastCredit[blockKey to player]
    }

    @Synchronized
    fun recordFire(blockKey: String, players: Collection<String>, tick: Long) {
        startNewRunIfChanged()
        firedBlocks += blockKey
        players.forEach {
            firedPlayers += blockKey to it
            lastCredit[blockKey to it] = tick
        }
    }

    @Synchronized
    fun clear() {
        firedBlocks.clear()
        firedPlayers.clear()
        lastCredit.clear()
        run = currentRunId()
    }

    private fun startNewRunIfChanged() {
        if (currentRunId() != run) {
            clear()
        }
    }
}
