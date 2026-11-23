package org.trackedout.scoreblock

import net.minecraft.particle.ParticleEffect
import net.minecraft.particle.ParticleTypes
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.server.world.ServerWorld
import net.minecraft.text.Text
import net.minecraft.util.Formatting
import net.minecraft.util.math.BlockPos
import org.slf4j.LoggerFactory
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val PARTICLE_COUNT = 12
private const val PARTICLE_SPREAD = 0.3
private const val PARTICLE_HEIGHT = 1.2

/** What happened when a score block was asked to fire. [message] says why, for the people who watch the block. */
data class FireReport(val fired: Boolean, val message: String)

/**
 * Shows what score blocks do behind the scenes, to the players who asked for it (`/score-block debug on`): a chat
 * line for every signal and every fire, and particles on the block, green when it fired and grey when it did not.
 * Players who do not watch see nothing. The server log gets the same lines when logging is on
 * (`/score-block debug log on`).
 */
object ScoreBlockDebug {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val watchers: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    @Volatile
    var logging = false

    fun isWatching(player: ServerPlayerEntity): Boolean = player.uuid in watchers

    fun watch(player: ServerPlayerEntity, enabled: Boolean) {
        if (enabled) watchers.add(player.uuid) else watchers.remove(player.uuid)
    }

    fun signal(world: ServerWorld, pos: BlockPos, powered: Boolean) {
        tell(world, pos, "signal ${if (powered) "on" else "off"}", Formatting.GRAY)
    }

    fun fired(world: ServerWorld, pos: BlockPos, report: FireReport) {
        val verb = if (report.fired) "fired: " else "did not fire: "
        tell(world, pos, verb + report.message, if (report.fired) Formatting.GREEN else Formatting.YELLOW)
        showParticles(world, pos, if (report.fired) ParticleTypes.HAPPY_VILLAGER else ParticleTypes.SMOKE)
    }

    private fun tell(world: ServerWorld, pos: BlockPos, message: String, format: Formatting) {
        val line = "Score block ${pos.x} ${pos.y} ${pos.z} $message"
        if (logging) {
            logger.info("[score-block debug] $line")
        }
        watchersIn(world).forEach { it.sendMessage(Text.literal(line).formatted(format), false) }
    }

    private fun showParticles(world: ServerWorld, pos: BlockPos, particle: ParticleEffect) {
        watchersIn(world).forEach { viewer ->
            world.spawnParticles(
                viewer, particle, true, false,
                pos.x + 0.5, pos.y + PARTICLE_HEIGHT, pos.z + 0.5,
                PARTICLE_COUNT, PARTICLE_SPREAD, PARTICLE_SPREAD, PARTICLE_SPREAD, 0.0,
            )
        }
    }

    private fun watchersIn(world: ServerWorld): List<ServerPlayerEntity> = world.players.filter { isWatching(it) }
}
