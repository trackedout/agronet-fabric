package org.trackedout.scoreblock

import net.minecraft.server.MinecraftServer

/** Tags and teams as the running server has them */
class VanillaPlayerFacts(private val server: MinecraftServer) : PlayerFacts {
    override fun hasTag(player: String, tag: String) = server.playerManager.getPlayer(player)?.commandTags?.contains(tag) ?: false

    override fun isOnTeam(player: String, team: String) = server.scoreboard.getScoreHolderTeam(player)?.name == team
}
