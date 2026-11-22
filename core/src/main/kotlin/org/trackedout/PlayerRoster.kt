package org.trackedout

/**
 * The names of the players on the server, refreshed once per tick by the Minecraft module so that the
 * heartbeat thread never touches the game's player list. Spectators are online but not active.
 */
class PlayerRoster {
    @Volatile
    var all: List<String> = emptyList()
        private set

    @Volatile
    var active: List<String> = emptyList()
        private set

    fun update(all: List<String>, active: List<String>) {
        this.all = all
        this.active = active
    }
}
