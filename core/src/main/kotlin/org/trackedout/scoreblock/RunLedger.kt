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
    private val blockFires = mutableMapOf<String, Int>()
    private val playerFires = mutableMapOf<Pair<String, String>, Int>()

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

    /** How many times the block fired in this run */
    @Synchronized
    fun blockFireCount(blockKey: String): Int {
        startNewRunIfChanged()
        return blockFires[blockKey] ?: 0
    }

    /** How many times the block credited [player] in this run */
    @Synchronized
    fun playerFireCount(blockKey: String, player: String): Int {
        startNewRunIfChanged()
        return playerFires[blockKey to player] ?: 0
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
        blockFires.merge(blockKey, 1, Int::plus)
        players.forEach {
            firedPlayers += blockKey to it
            lastCredit[blockKey to it] = tick
            playerFires.merge(blockKey to it, 1, Int::plus)
        }
    }

    @Synchronized
    fun clear() {
        firedBlocks.clear()
        firedPlayers.clear()
        lastCredit.clear()
        blockFires.clear()
        playerFires.clear()
        run = currentRunId()
    }

    private fun startNewRunIfChanged() {
        if (currentRunId() != run) {
            clear()
        }
    }
}
