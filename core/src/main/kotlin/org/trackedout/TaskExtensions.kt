package org.trackedout

import org.trackedout.client.apis.TasksApi
import org.trackedout.client.models.Task
import org.trackedout.client.models.TasksIdPatchRequest

fun Task.updateState(api: TasksApi, state: String) {
    api.tasksIdPatch(this.id!!, TasksIdPatchRequest(state))
}

fun TasksApi.sendPlayerToLobby(playerName: String) {
    this.tasksPost(
        Task(
            server = "lobby",
            type = "bungee-message",
            arguments = listOf("ConnectOther", playerName, "lobby"),
        )
    )
}
