package org.trackedout

import org.slf4j.LoggerFactory
import java.util.concurrent.Executors

/** Runs blocking work, such as API calls, off the server thread */
fun interface AsyncRunner {
    fun run(task: () -> Unit)
}

/** Runs each task on a daemon thread of a shared pool, and logs a task that throws */
object PooledAsyncRunner : AsyncRunner {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "agronet-async").apply { isDaemon = true }
    }

    override fun run(task: () -> Unit) {
        pool.execute {
            try {
                task()
            } catch (e: Exception) {
                logger.error("Async task failed: ${e.message}", e)
            }
        }
    }
}
