package com.lumen.launcher.launch

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * A spawned Minecraft process plus the paths and timestamp the UI needs to show it.
 *
 * The log tail lives here rather than in the crash viewer because the crash viewer only sees
 * the crash report after the process is dead: the "last 400 lines" must be captured while
 * the game runs.
 */
data class GameLaunch(
    val process: Process,
    val command: CommandLineBuilder.Command,
    val logFile: Path,
    val startedAt: Long,
) {
    /** Live tail of the merged stdout/stderr of the game, capped at [GameLauncher.RING_LINES]. */
    private val ring = ConcurrentLinkedDeque<String>()

    internal fun record(line: String) {
        ring.addLast(line)
        while (ring.size > GameLauncher.RING_LINES) ring.pollFirst()
    }

    /** Last lines of game output, oldest first. Safe to call at any time, from any thread. */
    fun logTail(maxLines: Int = GameLauncher.RING_LINES): List<String> =
        ring.toList().takeLast(maxLines.coerceAtLeast(0))

    /** True while the process is alive. See [GameLauncher.isRunning]. */
    val isRunning: Boolean get() = process.isAlive
}

/**
 * Spawns the game and owns its output.
 *
 * Rules encoded here, from the launch requirements:
 * - The command is always a **list** of arguments — `ProcessBuilder.command(...)`. Never a
 *   single shell string, so a path with a space or a modifier name with `&&` cannot change
 *   what is executed.
 * - stdout and stderr are merged into one stream. A crash stack trace is only useful with
 *   the log lines interleaved above it.
 * - Nothing is written into the working directory: the log path is passed in by the caller.
 * - Exiting is not exceptional. The caller observes [GameLaunch.process] / [awaitExit]; this
 *   class never throws on a non-zero exit code.
 */
class GameLauncher(private val logDir: Path = AppPaths.logs) {

    /**
     * Spawn the game, teeing its output into [logFile] and into the in-memory ring buffer.
     *
     * The copy runs on a daemon thread so the launcher UI can never hang on a game that
     * stops printing, and so `awaitExit` returns as soon as the JVM exits regardless of whether
     * every line has been drained.
     */
    fun start(
        javaExecutable: Path,
        command: CommandLineBuilder.Command,
        workingDir: Path,
        logFile: Path,
    ): GameLaunch {
        if (!Files.isRegularFile(javaExecutable)) {
            throw lumenError(
                ErrorCode.JAVA_MISSING,
                "Не найден java.exe: $javaExecutable",
                RecoveryAction.InstallJava,
            )
        }
        val targetLog = logFile.toAbsolutePath().normalize()
        Files2.ensureDir(logDir)
        Files2.ensureParent(targetLog)

        val builder = ProcessBuilder(command.asList)
        builder.directory(workingDir.toFile())
        builder.redirectErrorStream(true)

        val startedAt = System.currentTimeMillis()
        val process = try {
            builder.start()
        } catch (e: IOException) {
            throw com.lumen.launcher.util.lumenError(
                ErrorCode.PROCESS_FAILED,
                "Не удалось запустить игру: ${e.message ?: "неизвестная ошибка"}",
                RecoveryAction.None,
                e,
            )
        }

        val launch = GameLaunch(process, command, targetLog, startedAt)
        startOutputPump(process, targetLog, launch)
        return launch
    }

    private fun startOutputPump(process: Process, logFile: Path, launch: GameLaunch) {
        val thread = Thread({
            try {
                OutputStreamWriter(
                    Files.newOutputStream(logFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND),
                    StandardCharsets.UTF_8,
                ).use { out ->
                    BufferedReader(
                        java.io.InputStreamReader(process.inputStream, StandardCharsets.UTF_8),
                    ).use { reader ->
                        var line: String? = reader.readLine()
                        while (line != null) {
                            launch.record(line)
                            synchronized(out) {
                                out.write(line)
                                out.write("\n")
                            }
                            line = reader.readLine()
                        }
                    }
                    out.flush()
                }
            } catch (_: IOException) {
                // The game killed the pipe mid-print, or the disk filled. The process outcome
                // is still reported through the ring buffer and the exit code.
            }
        }, "lumen-game-output")
        thread.isDaemon = true
        thread.start()
    }

    /** True while the game is still running. */
    fun isRunning(launch: GameLaunch): Boolean = launch.process.isAlive

    /**
     * Wait for the game to exit and return its exit code.
     *
     * Throws only if the wait is interrupted; a crashed game simply returns its non-zero code.
     */
    suspend fun awaitExit(launch: GameLaunch): Int {
        try {
            runInterruptible(Dispatchers.IO) { launch.process.waitFor() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw java.util.concurrent.CancellationException("Ожидание игры прервано")
        }
        return launch.process.exitValue()
    }

    companion object {
        /** Number of lines kept for the crash viewer / live log view. */
        const val RING_LINES = 400
    }
}

/** Convenience: wait on a [GameLaunch] without holding a [GameLauncher] instance. */
suspend fun GameLaunch.awaitExit(): Int =
    withContext(Dispatchers.IO) { process.waitFor() }