package org.trackedout.tasks

import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket
import net.minecraft.server.MinecraftServer
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.Identifier
import org.trackedout.bungeeCordMessage

private const val TANGO_CAM = "TangoCam"

class FabricTaskHost(private val server: MinecraftServer) : TaskHost {
    override fun onlinePlayerNames(): List<String> = server.playerManager.playerList
        .map { it.gameProfile.name }
        .filter { !it.equals(TANGO_CAM, ignoreCase = true) }

    override fun stopServer() {
        if (server.isRunning) {
            server.stop(false)
        }
    }

    override fun broadcast(message: String) {
        server.overworld.players.forEach { player ->
            player.sendMessage(Text.literal(message).formatted(Formatting.DARK_AQUA))
        }
    }

    override fun sendProxyMessage(playerName: String, arguments: List<String>): Boolean {
        val player = server.overworld.players.find { it.gameProfile.name == playerName } ?: return false
        player.networkHandler.sendPacket(
            CustomPayloadS2CPacket(Identifier("bungeecord", "main"), bungeeCordMessage(*arguments.toTypedArray()))
        )
        return true
    }
}
