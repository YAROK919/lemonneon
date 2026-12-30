package com.lumen.launcher.launch

import com.lumen.launcher.util.Hashes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Тесты краш-диагностики.
 *
 * Ошибка здесь тихая и дорогая: если анализ не назовёт виновника, лаунчер предложит
 * «переустановить всё» и пользователь потеряет миры и конфиги. Поэтому проверяем и только
 * на реальных форматах стектрейсов, и на граничных случаях.
 */
class CrashAnalysisTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `анализ находит виновника из стека и классифицирует конфликт`() {
        val log = """
            ---- Minecraft Crash Report ----
            Description: Ticking entity

            net.fabricmc.loader.impl.FormattedException: Missing or unsupported mandatory dependencies
                at mod.jar.Main.init(Main.java:42)
            Caused by: java.lang.IllegalStateException: bad mixin
                at MC-BOOTSTRAP/mods/jei-1.21.jar::jei.platform
        """.trimIndent()
        val analysis = CrashReport.analyzeText(log)
        assertEquals(CrashKind.MOD_CONFLICT, analysis.kind)
        assertTrue(analysis.suspects.any { it.contains("jei", ignoreCase = true) })
    }

    @Test
    fun `нехватка памяти планирует увеличение до потолка`() {
        val analysis = CrashAnalysis(CrashKind.OUT_OF_MEMORY)
        val fixes = CrashFixPlanner.plan(
            analysis = analysis,
            knownMods = emptyList(),
            currentMemoryMb = 4096,
            totalMemoryMb = 16384,
            bisectAvailable = false,
        )
        val memory = fixes.filterIsInstance<CrashFix.RaiseMemory>().single()
        assertTrue(memory.toMb > memory.fromMb)
        assertTrue(memory.toMb <= 16384 - 2048)
    }

    @Test
    fun `битые файлы дают предложение проверить целостность`() {
        val fixes = CrashFixPlanner.plan(
            CrashAnalysis(CrashKind.CORRUPT_FILES),
            emptyList(),
            4096,
            bisectAvailable = false,
        )
        assertTrue(fixes.contains(CrashFix.VerifyIntegrity))
    }

    @Test
    fun `проверка целостности находит битый и отсутствующий файл`() = kotlinx.coroutines.runBlocking {
        val good = tempDir.resolve("good.jar")
        val bad = tempDir.resolve("bad.jar")
        val missing = tempDir.resolve("missing.jar")
        Files.write(good, "good".toByteArray(StandardCharsets.UTF_8))
        Files.write(bad, "tampered".toByteArray(StandardCharsets.UTF_8))
        val report = IntegrityChecker.verify(
            listOf(
                good to Hashes.sha1(good),
                bad to Hashes.sha1(good),
                missing to Hashes.sha1(good),
            ),
        )
        assertEquals(3, report.checked)
        assertEquals(2, report.broken.size)
        assertTrue(report.broken.any { it.missing })
        assertFalse(report.ok)
    }

    @Test
    fun `мастер сужает подозреваемых бинарным поиском`() {
        val mods = listOf("a.jar", "b.jar", "c.jar", "d.jar")
        var session = ModBisect.Session(
            candidates = mods,
            dependencies = mapOf("b.jar" to setOf("a.jar")),
        )
        repeat(12) {
            when (val step = ModBisect.nextStep(session)) {
                is ModBisect.Step.Test -> {
                    // Проблема есть только когда включён c.jar.
                    session = ModBisect.answer(session, problem = "c.jar" in step.enabled)
                }

                else -> Unit
            }
        }
        val result = ModBisect.nextStep(session)
        assertTrue(result is ModBisect.Step.Found, "мастер должен найти c.jar, а не $result")
        assertEquals("c.jar", (result as ModBisect.Step.Found).fileName)
    }

    @Test
    fun `проблема без модов означает что виноват не мод`() {
        var session = ModBisect.Session(candidates = listOf("a.jar", "b.jar"))
        val step = ModBisect.nextStep(session)
        assertTrue(step is ModBisect.Step.Test && step.enabled.isEmpty())
        session = ModBisect.answer(session, problem = true)
        assertEquals(ModBisect.Step.NotReproduced, ModBisect.nextStep(session))
    }

    @Test
    fun `отмена ответа возвращает предыдущий шаг`() {
        val session = ModBisect.Session(candidates = listOf("a.jar", "b.jar"))
        val answered = ModBisect.answer(session, true)
        assertEquals(1, answered.answers.size)
        assertEquals(0, ModBisect.undo(answered).answers.size)
        // После отмены первый шаг снова baseline.
        val step = ModBisect.nextStep(ModBisect.undo(answered))
        assertTrue(step is ModBisect.Step.Test && step.enabled.isEmpty())
    }

    @Test
    fun `история запусков сохраняется в SQLite`() {
        val db = com.lumen.launcher.db.Database.openInMemory()
        val run = com.lumen.launcher.db.LaunchRun(
            instanceId = 1,
            instanceName = "Тест",
            versionId = "1.21.1",
            loaderKind = "FABRIC",
            logPath = "logs/latest.log",
            exitCode = -1,
            startedAt = 1000,
            finishedAt = 5000,
            durationMs = 4000,
        )
        val id = com.lumen.launcher.db.Queries.insertLaunchRun(db, run)
        val loaded = com.lumen.launcher.db.Queries.loadLaunchRuns(db, 1)
        assertEquals(1, loaded.size)
        assertEquals(id, loaded.first().id)
        assertEquals(4000, loaded.first().durationMs)
        assertEquals("FABRIC", loaded.first().loaderKind)
        db.close()
    }

    @Test
    fun `задача с ошибкой по файлу сохраняется и перечисляется`() {
        val db = com.lumen.launcher.db.Database.openInMemory()
        val task = com.lumen.launcher.db.TaskRecord(
            kind = "install",
            label = "Fabric 1.21.1",
            instanceId = 1,
            state = "failed",
            failedFiles = 1,
            fileErrors = mapOf("bad.jar" to com.lumen.launcher.db.FileError("SHA-1 mismatch")),
        )
        val id = com.lumen.launcher.db.Queries.insertTask(db, task)
        val loaded = com.lumen.launcher.db.Queries.loadTasks(db)
        assertEquals(1, loaded.size)
        assertEquals(id, loaded.first().id)
        assertEquals("SHA-1 mismatch", loaded.first().fileErrors["bad.jar"]?.error)
        db.close()
    }
}
