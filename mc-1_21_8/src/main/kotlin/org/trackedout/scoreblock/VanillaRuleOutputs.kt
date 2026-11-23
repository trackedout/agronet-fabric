package org.trackedout.scoreblock

import net.minecraft.server.MinecraftServer
import net.minecraft.util.Identifier
import org.slf4j.LoggerFactory
import org.trackedout.GameEventLog
import org.trackedout.client.models.Event

/** Chat, advancements and events for score blocks on a running server */
class VanillaRuleOutputs(
    private val server: MinecraftServer,
    private val gameEvents: GameEventLog,
    private val onGameEnded: (MinecraftServer) -> Unit,
) : RuleOutputs {
    private val logger = LoggerFactory.getLogger("Agronet")

    override fun tell(player: String, message: String) {
        server.playerManager.getPlayer(player)?.sendMessage(LegacyText.parse(message), false)
    }

    override fun grantAdvancement(player: String, advancement: String, criterion: String?) {
        val target = server.playerManager.getPlayer(player) ?: return
        val entry = Identifier.tryParse(advancement)?.let { server.advancementLoader.get(it) }
        if (entry == null) {
            logger.warn("A score block grants the advancement $advancement, which does not exist")
            return
        }
        val tracker = target.advancementTracker
        val criteria = criterion?.let { listOf(it) } ?: tracker.getProgress(entry).unobtainedCriteria.toList()
        criteria.forEach { tracker.grantCriterion(entry, it) }
    }

    override fun storeEvent(event: Event) {
        try {
            gameEvents.log(event) { onGameEnded(server) }
        } catch (e: Exception) {
            logger.error("A score block could not store the event ${event.name}: ${e.message}", e)
        }
    }
}
