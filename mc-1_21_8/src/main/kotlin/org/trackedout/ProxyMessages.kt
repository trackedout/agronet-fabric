package org.trackedout

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.minecraft.network.PacketByteBuf
import net.minecraft.network.codec.PacketCodec
import net.minecraft.network.packet.CustomPayload
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.util.Identifier
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * A plugin message for the Velocity proxy on the "bungeecord:main" channel.
 *
 * The proxy reads these with DataInputStream.readUTF, which expects Java Modified-UTF-8 (a 2-byte unsigned-short
 * length prefix). PacketByteBuf.writeString uses a VarInt length prefix instead, so every argument is encoded with
 * DataOutputStream.writeUTF and the raw bytes are written to the packet verbatim.
 */
class ProxyMessage(private val bytes: ByteArray) : CustomPayload {
    constructor(vararg arguments: String) : this(encode(arguments))

    override fun getId(): CustomPayload.Id<ProxyMessage> = ID

    companion object {
        val ID: CustomPayload.Id<ProxyMessage> = CustomPayload.Id(Identifier.of("bungeecord", "main"))

        private val CODEC: PacketCodec<PacketByteBuf, ProxyMessage> = CustomPayload.codecOf(
            { message, buffer -> buffer.writeBytes(message.bytes) },
            { buffer -> ProxyMessage(ByteArray(buffer.readableBytes()).also { buffer.readBytes(it) }) },
        )

        /** Lets the server send the message, which it cannot do for a channel it has not registered */
        fun register() {
            PayloadTypeRegistry.playS2C().register(ID, CODEC)
        }

        private fun encode(arguments: Array<out String>): ByteArray {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out -> arguments.forEach(out::writeUTF) }
            return bytes.toByteArray()
        }
    }
}

fun ServerPlayerEntity.sendToProxy(vararg arguments: String) {
    networkHandler.sendPacket(CustomPayloadS2CPacket(ProxyMessage(*arguments)))
}

fun ServerPlayerEntity.sendToLobby() = sendToProxy("ConnectOther", nameForScoreboard, "lobby")
