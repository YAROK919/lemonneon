package com.lumen.launcher.launch

import com.lumen.launcher.db.Database
import com.lumen.launcher.db.LaunchRun
import com.lumen.launcher.db.Queries
import com.lumen.launcher.versions.MinecraftVersion
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class PlaytimeTest {

    @Test
    fun `sessionDurationMs clamps negative clock skew to zero`() {
        assertEquals(0L, PlaytimeCalculator.sessionDurationMs(5_000L, 4_000L))
        assertEquals(12_500L, PlaytimeCalculator.sessionDurationMs(10_000L, 22_500L))
    }

    @Test
    fun `toHoursAndMinutes handles zero, sub-minute, minutes, and multi-hour totals`() {
        assertEquals(PlaytimeParts(0L, 0L), PlaytimeCalculator.toHoursAndMinutes(0L))
        assertEquals(PlaytimeParts(0L, 1L), PlaytimeCalculator.toHoursAndMinutes(1_000L))
        assertEquals(PlaytimeParts(0L, 45L), PlaytimeCalculator.toHoursAndMinutes(45L * 60_000L))
        assertEquals(PlaytimeParts(2L, 15L), PlaytimeCalculator.toHoursAndMinutes((2L * 60L + 15L) * 60_000L))
    }

    @Test
    fun `sumDurationsMs ignores negative entries and includes active session`() {
        val total = PlaytimeCalculator.sumDurationsMs(
            durationsMs = listOf(60_000L, -5_000L, 120_000L),
            activeStartedAtMs = 1_000L,
            nowMs = 61_000L,
        )
        assertEquals(240_000L, total)
    }

    @Test
    fun `totalPlaytimeMs aggregates across instances and filters by instanceId`() {
        val db = Database.openInMemory()
        try {
            Queries.insertLaunchRun(
                db,
                LaunchRun(
                    instanceId = 1L,
                    instanceName = "Survival",
                    versionId = "1.21.4",
                    loaderKind = "FABRIC",
                    logPath = "a.log",
                    exitCode = 0,
                    startedAt = 0L,
                    finishedAt = 60_000L,
                    durationMs = 60_000L,
                ),
            )
            Queries.insertLaunchRun(
                db,
                LaunchRun(
                    instanceId = 1L,
                    instanceName = "Survival",
                    versionId = "1.21.4",
                    loaderKind = "FABRIC",
                    logPath = "b.log",
                    exitCode = 1,
                    startedAt = 100_000L,
                    finishedAt = 220_000L,
                    durationMs = 120_000L,
                ),
            )
            Queries.insertLaunchRun(
                db,
                LaunchRun(
                    instanceId = 2L,
                    instanceName = "PvP",
                    versionId = "1.21.4",
                    loaderKind = "FABRIC",
                    logPath = "c.log",
                    exitCode = 0,
                    startedAt = 300_000L,
                    finishedAt = 600_000L,
                    durationMs = 300_000L,
                ),
            )

            assertEquals(480_000L, Queries.totalPlaytimeMs(db))
            assertEquals(180_000L, Queries.totalPlaytimeMs(db, instanceId = 1L))
            assertEquals(300_000L, Queries.totalPlaytimeMs(db, instanceId = 2L))
        } finally {
            db.close()
        }
    }

    @Test
    fun `awaitAndRecord persists clean exit code 0 sessions with positive duration`(@TempDir dir: Path) =
        runBlocking {
            val db = Database.openInMemory()
            try {
                val request = LaunchRequest(
                    instanceId = 7L,
                    instanceName = "CleanRun",
                    gameDir = dir,
                    version = MinecraftVersion(id = "1.21.4"),
                    classpathJars = emptyList(),
                    clientJar = dir.resolve("client.jar"),
                    assetsRoot = dir.resolve("assets"),
                    assetIndexName = "1.21.4",
                    libraryRoot = dir.resolve("libs"),
                    javaExecutable = dir.resolve("java"),
                    account = LaunchAccount("Steve", "uuid", "token", "legacy", "0"),
                    memoryMb = 2048,
                    jvmArgs = emptyList(),
                    gameArgs = emptyList(),
                    windowWidth = null,
                    windowHeight = null,
                )
                val startedAt = System.currentTimeMillis() - 90_000L
                val process = ProcessBuilder("cmd.exe", "/c", "exit 0").start()
                val launch = GameLaunch(
                    process = process,
                    command = CommandLineBuilder.Command("cmd.exe", listOf("/c", "exit 0")),
                    logFile = dir.resolve("game.log"),
                    startedAt = startedAt,
                )

                val run = LaunchService().awaitAndRecord(
                    db = db,
                    request = request,
                    launch = launch,
                    loaderKind = "FABRIC",
                )

                assertEquals(0, run.exitCode)
                assertTrue(run.durationMs >= 85_000L, "Expected positive session duration, got ${run.durationMs}")
                val stored = Queries.loadLaunchRuns(db, instanceId = 7L)
                assertEquals(1, stored.size)
                assertEquals(0, stored.single().exitCode)
                assertEquals(run.durationMs, stored.single().durationMs)
                assertEquals(run.durationMs, Queries.totalPlaytimeMs(db, instanceId = 7L))
            } finally {
                db.close()
            }
        }
}
