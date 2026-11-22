package org.trackedout

import org.slf4j.LoggerFactory
import org.trackedout.client.models.Event

/** Posts the events a world logs with `/log-event`, and reacts to the ones that change the run's state */
class GameEventLog(private val postEvent: (Event) -> Event) {
    private val logger = LoggerFactory.getLogger("Agronet")

    /** Returns what the API stored. [onGameEnded] runs after the run is marked ended and before the event's handlers. */
    fun log(event: Event, onGameEnded: () -> Unit = {}): Event {
        val stored = postEvent(event)

        when (event.name) {
            "game-started" -> RunContext.gameStarted = true
            "game-ended" -> {
                RunContext.gameEnded = true
                onGameEnded()
            }
            "game-won" -> RunContext.gameWon = true
        }

        RunContext.drainEventHandlers(event.name!!).forEachIndexed { index, handler ->
            logger.info("Running event handler #$index for ${event.name}")
            try {
                handler(event)
            } catch (e: Exception) {
                logger.error("Error handling event handler #$index for ${event.name}", e)
            }
        }
        return stored
    }
}
