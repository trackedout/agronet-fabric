package org.trackedout.scoreblock

import org.trackedout.client.models.Event

/** What a score block does to the world besides changing scores. The server provides it. */
interface RuleOutputs {
    /** Sends a chat line to an online player. [message] still has its `&` color codes. */
    fun tell(player: String, message: String)

    /** Grants an advancement to an online player, or only its [criterion] */
    fun grantAdvancement(player: String, advancement: String, criterion: String?)

    /** Stores the event in dunga-dunga. It is called off the server thread. */
    fun storeEvent(event: Event)

    /** Does nothing, for a server that has no use for outputs */
    object None : RuleOutputs {
        override fun tell(player: String, message: String) = Unit

        override fun grantAdvancement(player: String, advancement: String, criterion: String?) = Unit

        override fun storeEvent(event: Event) = Unit
    }
}
