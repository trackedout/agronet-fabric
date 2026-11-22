package org.trackedout

private val SANDBOX_SLOT = Regex("^s4\\d\\d$")

/** League sandbox slots s400–s409, where the league's builders edit the world and nobody plays a run */
fun isSandboxServer(serverName: String): Boolean = SANDBOX_SLOT.matches(serverName)
