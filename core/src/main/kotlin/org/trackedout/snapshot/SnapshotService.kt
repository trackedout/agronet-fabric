package org.trackedout.snapshot

import org.slf4j.LoggerFactory
import org.trackedout.AsyncRunner
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private val SANDBOX_SLOT = Regex("^s4\\d\\d$")
private const val RESTIC_TIMEOUT_SECONDS = 300L
private const val HEARTBEAT_INTERVAL_MS = 15_000L

/** How a message about the snapshot should look to the player who asked for it */
enum class Tone { PROGRESS, SUCCESS, ERROR, QUIET }

fun interface SnapshotOutput {
    fun tell(tone: Tone, message: String)
}

/** Writes the world to disk the way the Minecraft version does it */
fun interface WorldSaver {
    /** Blocks until every chunk and player is on disk. Throws when the world could not be saved. */
    fun saveToDisk()
}

/**
 * Captures the current sandbox world into the per-world restic repo. Only valid on sandbox servers (slots s400–s409).
 *
 * The world lives on EFS at /efs/<worldSlug>/world. It is backed up by running restic in /efs/<worldSlug> on the
 * relative path "world", which matches how the entrypoint restores (`restic restore latest --target /efs/<worldSlug>`).
 * RESTIC_REPOSITORY, RESTIC_PASSWORD and the AWS role credentials are inherited from the entrypoint.
 */
class SnapshotService(
    private val serverName: String,
    private val worldSlug: String,
    private val async: AsyncRunner,
    private val backupCommand: List<String> = listOf("restic", "backup", "--tag", "snapshot", "world"),
    private val worldDirectory: File = File("/efs/$worldSlug"),
    private val progressIntervalMillis: Long = HEARTBEAT_INTERVAL_MS,
) {
    private val logger = LoggerFactory.getLogger("Agronet")
    private val snapshotInProgress = AtomicBoolean(false)

    /** Returns false when the snapshot was refused, after telling [output] why */
    fun create(world: WorldSaver, output: SnapshotOutput): Boolean {
        if (!SANDBOX_SLOT.matches(serverName)) {
            output.tell(Tone.ERROR, "Snapshots are only available on sandbox servers")
            return false
        }

        // Only one snapshot at a time: a second run would race the same world files on EFS and could push an
        // inconsistent backup. Overlapping invocations are rejected instead of queued.
        if (!snapshotInProgress.compareAndSet(false, true)) {
            output.tell(Tone.ERROR, "A snapshot is already in progress, please wait for it to finish")
            return false
        }

        output.tell(Tone.PROGRESS, "Snapshot: saving the world to disk…")
        async.run { backUp(world, output) }
        return true
    }

    private fun backUp(world: WorldSaver, output: SnapshotOutput) {
        try {
            world.saveToDisk()
            output.tell(Tone.PROGRESS, "Snapshot: world saved, uploading backup (this can take a minute or two)…")
            val log = runBackupCommand(output)
            logger.info("Snapshot created for world $worldSlug:\n$log")
            output.tell(Tone.SUCCESS, "Snapshot saved for $worldSlug")
        } catch (e: Exception) {
            logger.error("Failed to create snapshot for world $worldSlug", e)
            output.tell(Tone.ERROR, "Snapshot failed: ${e.message}")
        } finally {
            snapshotInProgress.set(false)
        }
    }

    private fun runBackupCommand(output: SnapshotOutput): String {
        val process = ProcessBuilder(backupCommand)
            .directory(worldDirectory)
            .redirectErrorStream(true)
            .start()

        // The upload is the long phase. A periodic message tells the player the command is still working.
        val progress = startProgressMessages(output)
        val log: String
        val finished: Boolean
        try {
            log = process.inputStream.bufferedReader().use { it.readText() }
            finished = process.waitFor(RESTIC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } finally {
            progress.interrupt()
        }

        if (!finished) {
            process.destroyForcibly()
            throw IllegalStateException("restic backup timed out after ${RESTIC_TIMEOUT_SECONDS}s")
        }
        if (process.exitValue() != 0) {
            throw IllegalStateException("restic backup failed (exit ${process.exitValue()}):\n$log")
        }
        return log
    }

    private fun startProgressMessages(output: SnapshotOutput): Thread {
        val thread = Thread {
            var elapsedSeconds = 0L
            try {
                while (!Thread.currentThread().isInterrupted) {
                    Thread.sleep(progressIntervalMillis)
                    elapsedSeconds += progressIntervalMillis / 1000
                    output.tell(Tone.QUIET, "Snapshot: still uploading… (${elapsedSeconds}s)")
                }
            } catch (_: InterruptedException) {
                // The backup finished, stop quietly
            }
        }
        thread.isDaemon = true
        thread.start()
        return thread
    }
}
