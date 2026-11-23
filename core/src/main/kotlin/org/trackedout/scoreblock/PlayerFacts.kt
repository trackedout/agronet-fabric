package org.trackedout.scoreblock

/** What conditions need to know about a player that only the game knows */
interface PlayerFacts {
    /** Only a player who is online has tags */
    fun hasTag(player: String, tag: String): Boolean

    fun isOnTeam(player: String, team: String): Boolean

    /** Knows nothing, so that every tag and team condition fails */
    object Unknown : PlayerFacts {
        override fun hasTag(player: String, tag: String) = false

        override fun isOnTeam(player: String, team: String) = false
    }
}
