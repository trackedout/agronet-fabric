package org.trackedout

import okhttp3.OkHttpClient
import org.trackedout.client.apis.CatalogApi
import org.trackedout.client.apis.ClaimApi
import org.trackedout.client.apis.EventsApi
import org.trackedout.client.apis.InventoryApi
import org.trackedout.client.apis.LeaguesApi
import org.trackedout.client.apis.ScoreApi
import org.trackedout.client.apis.TasksApi
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** One client per dunga-dunga API, all talking to [basePath] */
class ApiClients(basePath: String) {
    val events = EventsApi(basePath, httpClient())
    val inventory = InventoryApi(basePath, httpClient())
    val tasks = TasksApi(basePath, httpClient())
    val scores = ScoreApi(basePath, httpClient())
    val claims = ClaimApi(basePath, httpClient())
    val leagues = LeaguesApi(basePath, httpClient())
    val catalog = CatalogApi(basePath, httpClient())

    private fun httpClient() = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS.seconds.toJavaDuration())
        .callTimeout(CALL_TIMEOUT_SECONDS.seconds.toJavaDuration())
        .build()

    private companion object {
        const val CONNECT_TIMEOUT_SECONDS = 5
        const val CALL_TIMEOUT_SECONDS = 30
    }
}
