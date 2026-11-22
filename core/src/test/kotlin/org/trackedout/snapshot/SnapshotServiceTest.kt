package org.trackedout.snapshot

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class SnapshotServiceTest {
    @TempDir
    lateinit var directory: File

    private val told = mutableListOf<Pair<Tone, String>>()
    private val output = SnapshotOutput { tone, message -> told += tone to message }
    private var saves = 0
    private var saveFailure: Exception? = null

    private val world = WorldSaver { saves++; saveFailure?.let { throw it } }

    private fun service(
        serverName: String = "s400",
        command: List<String> = listOf("sh", "-c", "echo backed up"),
    ) = SnapshotService(serverName, "hungry-hermits", { it() }, command, directory, progressIntervalMillis = 60_000)

    @Test
    fun `a sandbox is saved and then backed up`() {
        val created = service().create(world, output)

        assertTrue(created)
        assertEquals(1, saves)
        assertEquals(
            listOf(Tone.PROGRESS, Tone.PROGRESS, Tone.SUCCESS),
            told.map { it.first },
        )
        assertEquals("Snapshot saved for hungry-hermits", told.last().second)
    }

    @Test
    fun `a server that is not a sandbox refuses`() {
        val created = service(serverName = "d801").create(world, output)

        assertFalse(created)
        assertEquals(0, saves)
        assertEquals(listOf(Tone.ERROR to "Snapshots are only available on sandbox servers"), told)
    }

    @Test
    fun `the backup runs in the world's directory`() {
        File(directory, "marker").writeText("here")

        service(command = listOf("sh", "-c", "test -f marker")).create(world, output)

        assertEquals(Tone.SUCCESS, told.last().first)
    }

    @Test
    fun `a failing backup reports its output`() {
        service(command = listOf("sh", "-c", "echo repo locked; exit 3")).create(world, output)

        val (tone, message) = told.last()
        assertEquals(Tone.ERROR, tone)
        assertTrue(message.startsWith("Snapshot failed: restic backup failed (exit 3)"), message)
        assertTrue(message.contains("repo locked"), message)
    }

    @Test
    fun `a world that cannot be saved is not backed up`() {
        saveFailure = IOException("disk full")

        service().create(world, output)

        assertEquals(listOf(Tone.PROGRESS, Tone.ERROR), told.map { it.first })
        assertEquals("Snapshot failed: disk full", told.last().second)
    }

    @Test
    fun `a second snapshot is refused while one is running and allowed after`() {
        val service = service()
        var refusedWhileRunning = false
        val reentrantWorld = WorldSaver { refusedWhileRunning = !service.create(world, output) }

        service.create(reentrantWorld, output)

        assertTrue(refusedWhileRunning)
        assertTrue(told.contains(Tone.ERROR to "A snapshot is already in progress, please wait for it to finish"))
        told.clear()
        assertTrue(service.create(world, output))
    }
}
