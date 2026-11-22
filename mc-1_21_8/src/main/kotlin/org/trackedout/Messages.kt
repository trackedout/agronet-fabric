package org.trackedout

import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.text.Text
import net.minecraft.util.Formatting

fun ServerPlayerEntity.sendMessage(message: String, format: Formatting) {
    sendMessage(Text.literal(message).formatted(format))
}
