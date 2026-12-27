package org.trackedout

import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.CommandOutput
import net.minecraft.text.Text

/** Runs [command] as the console and returns what it printed. A failing command prints its error instead of throwing */
fun MinecraftServer.executeConsoleCommand(command: String): List<String> {
    val lines = mutableListOf<String>()
    val output = object : CommandOutput {
        override fun sendMessage(message: Text) {
            lines.add(message.string)
        }

        override fun shouldReceiveFeedback() = true
        override fun shouldTrackOutput() = true
        override fun shouldBroadcastConsoleToOps() = false
    }
    commandManager.executeWithPrefix(commandSource.withOutput(output), command)
    return lines
}
