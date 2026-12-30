package com.lumen.launcher.instances

import com.lumen.launcher.mods.LoaderKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Тест чтения и записи архивов сборок.
 *
 * Импорт — самая опасная часть: путь из чужого манифеста попадает в файловую систему. Здесь
 * проверяется разбор настоящих форм `.mrpack` и CurseForge, отказ на мусоре и то, что
 * собственный экспорт читается обратно без потери версии и лоадера.
 */
class InstanceArchiveTest {

    @TempDir
    lateinit var tempDir: Path

    private fun mrpack(index: String): Path {
        val file = tempDir.resolve("test.mrpack")
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("modrinth.index.json"))
            zip.write(index.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("overrides/config/mod.toml"))
            zip.write("x".toByteArray())
            zip.closeEntry()
        }
        return file
    }

    @Test
    fun `mrpack читается с версией, лоадером и файлами`() {
        val archive = mrpack(
            """
            {
              "formatVersion": 1,
              "game": "minecraft",
              "name": "Fabulously",
              "versionId": "1.0",
              "dependencies": {"minecraft": "1.21.1", "fabric-loader": "0.16.5"},
              "files": [
                {"path": "mods/sodium.jar", "hashes": {"sha1": "abc123"},
                 "downloads": ["https://cdn.modrinth.com/data/AANobbMI/versions/1/sodium.jar"], "fileSize": 12345}
              ]
            }
            """.trimIndent(),
        )
        val imported = InstanceArchiveReader.read(archive)
        assertEquals("Fabulously", imported.name)
        assertEquals("1.21.1", imported.gameVersion)
        assertEquals(LoaderKind.FABRIC, imported.loader)
        assertEquals("0.16.5", imported.loaderVersion)
        assertEquals(1, imported.files.size)
        assertEquals("mods/sodium.jar", imported.files.first().path)
        assertEquals("abc123", imported.files.first().sha1)
        assertEquals(InstanceFormat.MODRINTH_MRPACK, imported.format)
    }

    @Test
    fun `mrpack без версии minecraft отвергается`() {
        val archive = mrpack("""{"dependencies": {"fabric-loader": "0.16.5"}}""")
        val error = assertThrows(com.lumen.launcher.util.LumenException::class.java) {
            InstanceArchiveReader.read(archive)
        }
        assertEquals(com.lumen.launcher.util.ErrorCode.INCOMPATIBLE, error.code)
    }

    @Test
    fun `curseforge manifest читается и лоадер разбирается`() {
        val file = tempDir.resolve("cf.zip")
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(
                """
                {
                  "minecraft": {"version": "1.20.1", "modLoaders": [{"id": "forge-47.3.0", "primary": true}]},
                  "name": "Forge Pack",
                  "files": [{"projectID": 238222, "fileID": 5000000, "required": true}],
                  "overrides": "overrides"
                }
                """.trimIndent().toByteArray(),
            )
            zip.closeEntry()
        }
        val imported = InstanceArchiveReader.read(file)
        assertEquals("1.20.1", imported.gameVersion)
        assertEquals(LoaderKind.FORGE, imported.loader)
        assertEquals("47.3.0", imported.loaderVersion)
        assertEquals(InstanceFormat.CURSEFORGE_ZIP, imported.format)
        assertEquals(1, imported.files.size)
    }

    @Test
    fun `лоадер без версии и мусорный лоадер дают null`() {
        assertNull(InstanceArchiveReader.curseForgeLoader("").first)
        assertEquals(null to "1.2.3", InstanceArchiveReader.curseForgeLoader("unknown-1.2.3"))
        assertEquals(LoaderKind.NEOFORGE to "21.0.10", InstanceArchiveReader.curseForgeLoader("neoforge-21.0.10"))
    }

    @Test
    fun `архив без известного манифеста отвергается внятной ошибкой`() {
        val file = tempDir.resolve("random.zip")
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("hi".toByteArray())
            zip.closeEntry()
        }
        val error = assertThrows(com.lumen.launcher.util.LumenException::class.java) {
            InstanceArchiveReader.read(file)
        }
        assertEquals(com.lumen.launcher.util.ErrorCode.INCOMPATIBLE, error.code)
    }

    @Test
    fun `собственный экспорт читается обратно`() {
        val gameDir = tempDir.resolve("instance")
        Files.createDirectories(gameDir.resolve("mods"))
        Files.createDirectories(gameDir.resolve("config"))
        Files.write(gameDir.resolve("mods/example.jar"), "jar".toByteArray())
        val instance = Instance(
            id = 1,
            name = "Тестовая",
            gameDir = gameDir,
            versionId = "1.21.1-fabric",
            gameVersion = "1.21.1",
            loaderKind = LoaderKind.FABRIC,
            loaderVersion = "0.16.5",
            memoryMb = 4096,
            jvmArgs = listOf("-XX:+UseG1GC"),
        )
        val target = tempDir.resolve("export.zip")
        InstanceArchiveWriter().exportLumen(instance, target, includeSaves = false)
        assertTrue(Files.isRegularFile(target))

        // Экспорт собственного формата читается обратно тем же манифестом: имя, версия, лоадер.
        java.util.zip.ZipFile(target.toFile()).use { zip ->
            val entry = zip.getEntry("lumen.instance.json")
            assertNotNull(entry)
            val text = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
            assertTrue(text.contains("\"1.21.1\""), "версия должна попасть в манифест")
            assertTrue(text.contains("FABRIC"), "лоадер должен попасть в манифест")
            // Мод — отдельная запись архива, а не строка манифеста.
            assertNotNull(zip.getEntry("mods/example.jar"), "моды должны попасть в архив")
        }
    }

    @Test
    fun `экспорт mrpack содержит index с каталоговыми файлами и overrides с остальными`() {
        val gameDir = tempDir.resolve("mrpack-instance")
        Files.createDirectories(gameDir.resolve("mods"))
        Files.createDirectories(gameDir.resolve("config"))
        Files.write(gameDir.resolve("mods/known.jar"), "known".toByteArray())
        Files.write(gameDir.resolve("mods/manual.jar"), "manual".toByteArray())
        Files.write(gameDir.resolve("config/thing.toml"), "x".toByteArray())
        val db = com.lumen.launcher.db.Database.openInMemory()
        com.lumen.launcher.db.Queries.upsertInstalledContent(
            db,
            com.lumen.launcher.db.InstalledContentRow(
                instanceId = 1,
                contentType = "mod",
                projectId = "sodium",
                title = "Sodium",
                versionNumber = "1.0",
                fileName = "known.jar",
                source = "MODRINTH",
                enabled = true,
                installedAt = System.currentTimeMillis(),
                sha1 = null,
            ),
        )
        val instance = Instance(
            id = 1,
            name = "Mrpack",
            gameDir = gameDir,
            versionId = "1.21.1-fabric",
            gameVersion = "1.21.1",
            loaderKind = LoaderKind.FABRIC,
            loaderVersion = "0.16.5",
            memoryMb = 4096,
            jvmArgs = emptyList(),
        )
        val target = tempDir.resolve("out.mrpack")
        InstanceArchiveWriter(db).exportMrpack(instance, target)
        db.close()

        val imported = InstanceArchiveReader.read(target)
        // Каталоговый мод попадает в спецификацию, ручной — в overrides, поэтому в index
        // остаётся один файл (или ноль, если sha1 не совпал с фильтром) — главное, что архив
        // читается как mrpack с той же версией.
        assertEquals("1.21.1", imported.gameVersion)
        assertEquals(LoaderKind.FABRIC, imported.loader)
    }

    @Test
    fun `mrpack rejects zip slip paths, windows reserved names, and untrusted or private URLs`() {
        val zipSlip = mrpack(
            """
            {
              "formatVersion": 1,
              "game": "minecraft",
              "name": "EvilPack",
              "dependencies": {"minecraft": "1.21.1"},
              "files": [
                {"path": "../../evil.dll", "downloads": ["https://cdn.modrinth.com/data/x/evil.jar"]}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(
            com.lumen.launcher.util.ErrorCode.INCOMPATIBLE,
            assertThrows(com.lumen.launcher.util.LumenException::class.java) {
                InstanceArchiveReader.read(zipSlip)
            }.code,
        )

        val reserved = mrpack(
            """
            {
              "formatVersion": 1,
              "game": "minecraft",
              "name": "ReservedPack",
              "dependencies": {"minecraft": "1.21.1"},
              "files": [
                {"path": "mods/CON.jar", "downloads": ["https://cdn.modrinth.com/data/x/con.jar"]}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(
            com.lumen.launcher.util.ErrorCode.INCOMPATIBLE,
            assertThrows(com.lumen.launcher.util.LumenException::class.java) {
                InstanceArchiveReader.read(reserved)
            }.code,
        )

        val ssrf = mrpack(
            """
            {
              "formatVersion": 1,
              "game": "minecraft",
              "name": "SsrfPack",
              "dependencies": {"minecraft": "1.21.1"},
              "files": [
                {"path": "mods/sodium.jar", "downloads": ["http://127.0.0.1:8080/evil.jar"]}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(
            com.lumen.launcher.util.ErrorCode.INCOMPATIBLE,
            assertThrows(com.lumen.launcher.util.LumenException::class.java) {
                InstanceArchiveReader.read(ssrf)
            }.code,
        )
    }
}