package org.trackedout.data

import org.slf4j.Logger

const val RETRY_ATTEMPTS = 3
const val RETRY_DELAY_MILLIS = 2000L

/** Runs [block] up to [attempts] times, logging every failure, and rethrows the last one. */
fun <T> retrying(
    description: String,
    logger: Logger,
    attempts: Int = RETRY_ATTEMPTS,
    delayMillis: Long = RETRY_DELAY_MILLIS,
    block: () -> T,
): T {
    var lastFailure: Exception? = null
    repeat(attempts) { attempt ->
        try {
            return block()
        } catch (e: Exception) {
            lastFailure = e
            logger.error("Attempt ${attempt + 1}/$attempts to $description failed: ${e.message}")
            if (attempt < attempts - 1) {
                Thread.sleep(delayMillis)
            }
        }
    }
    throw checkNotNull(lastFailure)
}
