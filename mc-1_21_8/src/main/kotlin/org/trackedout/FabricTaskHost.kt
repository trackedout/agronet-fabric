package org.trackedout

import net.minecraft.server.MinecraftServer
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import org.trackedout.tasks.TaskHost

class FabricTaskHost(private val server: MinecraftServer) : TaskHost {
    override fun onlinePlayerNames(): List<String> = server.playerManager.playerList.map { it.nameForScoreboard }

    override fun stopServer() {
        if (server.isRunning) {
            server.stop(false)
        }
    }

    override fun broadcast(message: String) {
        server.playerManager.playerList.forEach { it.sendMessage(Text.literal(message).formatted(Formatting.DARK_AQUA)) }
    }

    override fun sendProxyMessage(playerName: String, arguments: List<String>): Boolean {
        val player = server.playerManager.playerList.find { it.nameForScoreboard == playerName } ?: return false
        player.sendToProxy(*arguments.toTypedArray())
        return true
    }
}
