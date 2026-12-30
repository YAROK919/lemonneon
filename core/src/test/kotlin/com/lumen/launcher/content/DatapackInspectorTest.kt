package com.lumen.launcher.content

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DatapackInspectorTest {

    @Test
    fun `reads pack_version data from client jar version json`(@TempDir dir: Path) {
        val jar = writeZip(
            dir.resolve("1.21.4.jar"),
            mapOf(
                "version.json" to """{"id":"1.21.4","pack_version":{"resource":46,"data":61}}""",
            ),
        )
        assertEquals(61, DatapackInspector.expectedDataPackFormat(jar))
    }

    @Test
    fun `valid 1_21 datapack passes with no errors or warnings`(@TempDir dir: Path) {
        val pack = writeZip(
            dir.resolve("valid-121.zip"),
            mapOf(
                "pack.mcmeta" to """{"pack":{"pack_format":48,"description":"Demo"}}""",
                "data/demo/function/tick.mcfunction" to "say hi\n",
                "data/minecraft/tags/function/tick.json" to """{"values":["demo:tick"]}""",
            ),
        )
        val report = DatapackInspector.inspect(pack, expectedFormat = 48)
        assertTrue(report.valid, "Expected valid report, got errors=${report.errors}")
        assertEquals(48, report.packFormat)
        assertTrue(report.warnings.isEmpty(), "Expected no warnings, got ${report.warnings}")
    }

    @Test
    fun `warns on plural functions folder for 1_21 format`(@TempDir dir: Path) {
        val pack = writeZip(
            dir.resolve("legacy-layout.zip"),
            mapOf(
                "pack.mcmeta" to """{"pack":{"pack_format":48,"description":"Old layout"}}""",
                "data/demo/functions/load.mcfunction" to "say old\n",
            ),
        )
        val report = DatapackInspector.inspect(pack, expectedFormat = 48)
        assertTrue(report.valid)
        assertTrue(report.warnings.any { "data/<ns>/function" in it })
    }

    @Test
    fun `warns when tag references missing function`(@TempDir dir: Path) {
        val pack = writeZip(
            dir.resolve("broken-tag.zip"),
            mapOf(
                "pack.mcmeta" to """{"pack":{"pack_format":48,"description":"Missing fn"}}""",
                "data/demo/function/ok.mcfunction" to "say ok\n",
                "data/minecraft/tags/function/load.json" to """{"values":["demo:does_not_exist"]}""",
            ),
        )
        val report = DatapackInspector.inspect(pack, expectedFormat = 48)
        assertTrue(report.valid)
        assertTrue(report.warnings.any { "demo:does_not_exist" in it })
    }

    @Test
    fun `rejects zip without pack mcmeta or with zip slip`(@TempDir dir: Path) {
        val noMeta = writeZip(
            dir.resolve("no-meta.zip"),
            mapOf("data/demo/function/a.mcfunction" to "say a\n"),
        )
        assertFalse(DatapackInspector.inspect(noMeta).valid)

        val zipSlip = writeZip(
            dir.resolve("slip.zip"),
            mapOf(
                "pack.mcmeta" to """{"pack":{"pack_format":48,"description":"Bad"}}""",
                "../evil.txt" to "nope",
            ),
        )
        val slipReport = DatapackInspector.inspect(zipSlip)
        assertFalse(slipReport.valid)
        assertTrue(slipReport.errors.any { "небезопасный путь" in it })
    }

    @Test
    fun `supports supported_formats range`(@TempDir dir: Path) {
        val pack = writeZip(
            dir.resolve("range.zip"),
            mapOf(
                "pack.mcmeta" to """{"pack":{"pack_format":48,"supported_formats":[48,61],"description":"Range"}}""",
                "data/demo/function/load.mcfunction" to "say ok\n",
            ),
        )
        val report = DatapackInspector.inspect(pack, expectedFormat = 57)
        assertTrue(report.valid)
        assertEquals(48..61, report.supportedFormats)
        assertTrue(report.warnings.isEmpty())
    }

    @Test
    fun `generates starter template with version-appropriate folder name`(@TempDir dir: Path) {
        val newPack = DatapackInspector.generateStarterTemplate(dir, "my_pack", "Starter 1.21", 48)
        assertTrue(Files.isRegularFile(newPack.resolve("pack.mcmeta")))
        assertTrue(Files.isRegularFile(newPack.resolve("data/my_pack/function/load.mcfunction")))
        assertTrue(Files.isRegularFile(newPack.resolve("data/minecraft/tags/function/load.json")))

        val oldPack = DatapackInspector.generateStarterTemplate(dir.resolve("old"), "my_pack", "Starter 1.20", 26)
        assertTrue(Files.isRegularFile(oldPack.resolve("data/my_pack/functions/load.mcfunction")))
        assertTrue(Files.isRegularFile(oldPack.resolve("data/minecraft/tags/functions/load.json")))
        assertNull(DatapackInspector.expectedDataPackFormat(dir.resolve("missing.jar")))
    }

    private fun writeZip(target: Path, entries: Map<String, String>): Path {
        ZipOutputStream(Files.newOutputStream(target)).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return target
    }
}
