package org.trackedout

import net.fabricmc.api.ModInitializer
import org.slf4j.LoggerFactory

object Agronet : ModInitializer {
    private val logger = LoggerFactory.getLogger("Agronet")

    override fun onInitialize() {
        logger.info("Agronet for Minecraft 1.21.8 online (run ID: ${RunContext.runId})")
    }
}
