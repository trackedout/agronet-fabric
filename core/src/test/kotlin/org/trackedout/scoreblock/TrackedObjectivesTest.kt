package org.trackedout.scoreblock

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class TrackedObjectivesTest {
    @TempDir
    lateinit var directory: Path

    private val file get() = directory.resolve("data").resolve("tracked.json")

    @Test
    fun `a new world has none`() {
        assertEquals(emptySet<String>(), TrackedObjectives(file).all())
    }

    @Test
    fun `added objectives are remembered by the next start`() {
        TrackedObjectives(file).apply {
            add("hh.served")
            add("hh.tips")
            add("hh.served")
        }

        assertEquals(setOf("hh.served", "hh.tips"), TrackedObjectives(file).all())
    }

    @Test
    fun `an unreadable file starts empty instead of failing`() {
        Files.createDirectories(file.parent)
        Files.writeString(file, "{ broken")

        assertEquals(emptySet<String>(), TrackedObjectives(file).all())
    }

    @Test
    fun `no temporary file is left behind`() {
        TrackedObjectives(file).add("hh.served")

        assertEquals(listOf("tracked.json"), Files.list(file.parent).use { files -> files.map { it.fileName.toString() }.toList() })
    }

    @Test
    fun `an objective remembers what asked for it since the server started`() {
        val tracked = TrackedObjectives(file)

        tracked.add("hh.served", "world@1,2,3")
        tracked.add("hh.served", "world@4,5,6")

        assertEquals(setOf("world@1,2,3", "world@4,5,6"), tracked.originsOf("hh.served"))
    }

    @Test
    fun `an objective from the file has no origin until something asks for it`() {
        TrackedObjectives(file).add("hh.served")

        assertEquals(emptySet<String>(), TrackedObjectives(file).originsOf("hh.served"))
    }
}
