package com.lumen.launcher.launch

import com.lumen.launcher.version.BuildInfo
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

class SupportBundleExporterTest {

    @Test
    fun `exports atomic zip with redacted logs, crash report, and system summary without secrets`(@TempDir dir: Path) {
        val logsDir = Files.createDirectories(dir.resolve("logs"))
        val crashDir = Files.createDirectories(dir.resolve("crash-reports"))
        val runtimeDir = Files.createDirectories(dir.resolve("runtime"))
        Files.createDirectories(runtimeDir.resolve("java-21"))

        // Sensitive files sitting next to logs must never be included.
        Files.writeString(dir.resolve("credentials.bin"), "dpapi:SECRET_BLOB", StandardCharsets.UTF_8)
        Files.writeString(dir.resolve("lumen.db"), "sqlite-binary", StandardCharsets.UTF_8)

        Files.writeString(
            logsDir.resolve("lumen.log"),
            "INFO Path C:\\Users\\Ярослав\\AppData\\Roaming\\Lumen header x-api-key: CF_SECRET_999\n",
            StandardCharsets.UTF_8,
        )
        Files.writeString(
            logsDir.resolve("errors.log"),
            "WARN Authorization: Bearer bearer_secret_12345\n",
            StandardCharsets.UTF_8,
        )
        Files.writeString(
            crashDir.resolve("crash-2026-12-26.txt"),
            "java.lang.OutOfMemoryError at C:\\Users\\Ярослав\\instances\\test\n",
            StandardCharsets.UTF_8,
        )

        val targetZip = dir.resolve("out").resolve("lumen-support.zip")
        SupportBundleExporter.export(
            target = targetZip,
            input = SupportBundleExporter.BundleInput(
                logsDir = logsDir,
                runtimeDir = runtimeDir,
                crashReportsDir = crashDir,
                extraSecrets = listOf("CF_SECRET_999"),
            ),
        )

        assertTrue(Files.isRegularFile(targetZip))
        assertFalse(Files.exists(targetZip.resolveSibling("${targetZip.fileName}.part")))

        ZipFile(targetZip.toFile()).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertTrue("system-summary.txt" in names)
            assertTrue("logs/lumen.log" in names)
            assertTrue("logs/errors.log" in names)
            assertTrue("crash-report/crash-2026-12-26.txt" in names)
            assertFalse(names.any { it.contains("credentials") || it.endsWith(".db") || it.endsWith(".key") })

            val summary = zip.getInputStream(zip.getEntry("system-summary.txt")).readAllBytes().toString(StandardCharsets.UTF_8)
            assertTrue(summary.contains(BuildInfo.APP_VERSION))
            assertTrue(summary.contains("Physical RAM:"))
            assertTrue(summary.contains("java-21"))

            val mainLog = zip.getInputStream(zip.getEntry("logs/lumen.log")).readAllBytes().toString(StandardCharsets.UTF_8)
            assertFalse(mainLog.contains("Ярослав"))
            assertFalse(mainLog.contains("CF_SECRET_999"))
            assertTrue(mainLog.contains("<USER>"))

            val errLog = zip.getInputStream(zip.getEntry("logs/errors.log")).readAllBytes().toString(StandardCharsets.UTF_8)
            assertFalse(errLog.contains("bearer_secret_12345"))

            val crash = zip.getInputStream(zip.getEntry("crash-report/crash-2026-12-26.txt")).readAllBytes().toString(StandardCharsets.UTF_8)
            assertFalse(crash.contains("Ярослав"))
            assertTrue(crash.contains("<USER>"))
        }
    }
}
