package org.trackedout

import org.trackedout.client.models.Event
import org.trackedout.data.BrillianceCard
import org.trackedout.data.CatalogStore
import org.trackedout.data.LeagueCatalog
import org.trackedout.data.LeagueRegistry
import org.trackedout.data.find

import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

data object RunContext {
    var serverStartTimestamp: Instant = Instant.now()
    var serverName = "unknown"
    var dungeonType = "default" // The world slug (DUNGEON_TYPE), e.g. "default" or "do2-s2", used for dungeon routing

    // What the instance loaded at boot, exported by the entrypoint. Null when not provided.
    var worldSlug: String? = null
    var worldSnapshot: String? = null
    var runId = UUID.randomUUID().toString()
    var initialized = false
    var gameStarted = false
    var gameEnded = false
    var gameWon = false
    var suppressCardDeletion = false

    // The player who queued; the run plays their deck. Party members share the claim.
    var claimOwner: String? = null
    var runPlayers: Set<String> = emptySet()
    private var deckHandedOut = false

    fun worldMetadata(): Map<String, String> = listOfNotNull(
        worldSlug?.let { "world" to it },
        worldSnapshot?.let { "snapshot" to it },
    ).toMap()

    fun isRunPlayer(playerName: String) = playerName in runPlayers

    // Anyone on an initialized run who is not its owner is a co-op player (the owner opens the world to them)
    fun isCoopJoiner(playerName: String) = initialized && claimOwner != null && playerName != claimOwner

    // True exactly once, when the claim owner first joins, so a rejoin does not get a second deck
    @Synchronized
    fun takeDeckHandout(playerName: String): Boolean {
        if (deckHandedOut || playerName != claimOwner) {
            return false
        }
        deckHandedOut = true
        return true
    }

    private val eventHandlers = ConcurrentHashMap<String, MutableSet<(Event) -> Unit>>()

    fun addEventHandler(eventName: String, handler: (Event) -> Unit) {
        eventHandlers
            .computeIfAbsent(eventName) { ConcurrentHashMap.newKeySet() }
            .add(handler)
    }

    fun drainEventHandlers(key: String): Set<(Event) -> Unit> = eventHandlers.remove(key) ?: emptySet()

    lateinit var catalogStore: CatalogStore

    // The league of the run, known once the claim is loaded. Several leagues can share one world.
    var runLeague: String? = null

    // The run's league during a run, otherwise the world's leagues
    fun catalog(): LeagueCatalog = runLeague?.let { catalogStore.get(it) } ?: catalogStore.forWorld()

    // The league scores are stored under, which only a run has. A sandbox has no run, so nothing is stored there
    fun scoreSlug(): String? = if (initialized) runLeague else null

    // False for a league that is not Decked Out: it has no cards, so its players get no deck
    fun runHasCatalog(): Boolean = runLeague?.let { catalogStore.hasCatalog(it) } ?: false

    private val playerContextMap: ConcurrentMap<String, PlayerContext> = ConcurrentHashMap()

    // Tracks how many of each dungeon item was given to a player on join
    private val itemsGivenOnJoin = ConcurrentHashMap<String, MutableMap<String, Int>>()

    fun recordItemGiven(playerName: String, itemName: String) {
        itemsGivenOnJoin
            .computeIfAbsent(playerName) { ConcurrentHashMap() }
            .merge(itemName, 1, Int::plus)
    }

    fun getItemsGivenOnJoin(playerName: String): Map<String, Int> {
        return itemsGivenOnJoin.getOrDefault(playerName, emptyMap())
    }

    fun addPlayerContext(playerName: String, context: PlayerContext) {
        val map = playerContextMap.getOrDefault(playerName, mapOf())
        playerContextMap[playerName] = map + context
    }

    fun playerContext(playerName: String): PlayerContext {
        return playerContextMap.getOrDefault(playerName, mapOf())
    }

    fun findCard(cardKey: String): BrillianceCard? {
        return catalog().cards.find(cardKey)
    }
}

typealias PlayerContext = Map<String, String>

// The league `slug` is the canonical run identifier network-wide. Claim metadata
// carries it under the "slug" key; default to the practice league.
fun PlayerContext.runType(): String {
    return this.getOrDefault("slug", "do2-s2-practice")
}

fun PlayerContext.fullRunType(): String {
    return this.runType()
}
