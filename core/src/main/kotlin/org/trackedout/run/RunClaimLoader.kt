package org.trackedout.run

import org.slf4j.LoggerFactory
import org.trackedout.RunContext
import org.trackedout.client.apis.ClaimApi
import org.trackedout.client.models.Claim
import org.trackedout.data.CatalogStore
import org.trackedout.data.CatalogUnavailableException
import org.trackedout.runType

private const val PARTY_PLAYERS_KEY = "party-players"
private const val RUN_ID_KEY = "run-id"
private const val IN_USE = "in-use"

/** The claims of one dungeon server, which is all the run needs from the API */
interface ClaimStore {
    fun acquiredClaimsOf(server: String): List<Claim>
    fun markInUse(claim: Claim, server: String, metadata: Map<String, String>)
}

class ApiClaimStore(private val claimApi: ClaimApi) : ClaimStore {
    override fun acquiredClaimsOf(server: String): List<Claim> =
        claimApi.claimsGet(state = "acquired", type = "dungeon", claimant = server).results.orEmpty()

    override fun markInUse(claim: Claim, server: String, metadata: Map<String, String>) {
        claimApi.claimsIdPatch(
            claim.id!!,
            claim.copy(id = null, state = IN_USE, claimant = server, metadata = metadata),
        )
    }
}

/**
 * The run's claim belongs to the player who queued. Party members share it, so whoever joins first
 * (owner or member) loads it for everyone in the party.
 */
class RunClaimLoader(
    private val claims: ClaimStore,
    private val catalogs: CatalogStore,
    private val refreshLeagues: () -> Unit,
) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /** Returns false when no claim of this server lists [playerName] */
    fun load(playerName: String): Boolean {
        val claim = claims.acquiredClaimsOf(RunContext.serverName).firstOrNull { playerName in runPlayersOf(it) }
        if (claim == null) {
            logger.error("No matching claim found for $playerName")
            return false
        }

        val runPlayers = runPlayersOf(claim)
        claim.metadata?.let { metadata -> runPlayers.forEach { RunContext.addPlayerContext(it, metadata) } }
        claim.metadata?.get(RUN_ID_KEY)?.let { RunContext.runId = it }
        val league = claim.metadata.orEmpty().runType()
        refreshLeaguesForRun()
        catalogs.refreshIfPresent(league)
        RunContext.runLeague = league
        RunContext.claimOwner = claim.player
        RunContext.runPlayers = runPlayers
        // TODO: Store deck-id - https://github.com/trackedout/agronet-fabric/issues/31
        logger.info("Setting state of Claim ${claim.id} to '$IN_USE' (players: $runPlayers)")
        claims.markInUse(claim, RunContext.serverName, claim.metadata.orEmpty() + RunContext.worldMetadata())
        RunContext.initialized = true
        return true
    }

    // A league changed since this server started (its initRunWithScores, for one) must apply to the run, so a failure refuses the run
    private fun refreshLeaguesForRun() {
        try {
            refreshLeagues()
        } catch (e: Exception) {
            throw CatalogUnavailableException("Leagues could not be loaded: ${e.message}", e)
        }
    }

    private fun runPlayersOf(claim: Claim): Set<String> {
        val partyPlayers = claim.metadata?.get(PARTY_PLAYERS_KEY).orEmpty().split(",").filter { it.isNotBlank() }
        return setOfNotNull(claim.player) + partyPlayers
    }
}
