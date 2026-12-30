package com.lumen.launcher.worlds

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * World backups are the only feature that touches the player's own data, and restore is the
 * one path where a crafted archive could write outside `saves/`. Both directions are pinned
 * here: the backup keeps at most N archives, and restore refuses traversal entries.
 */
class WorldServiceTest {

    @TempDir
    lateinit var temp: Path

    private fun gameDir(): Path = Files.createDirectories(temp.resolve("instance"))

    private fun world(name: String, files: Map<String, String> = mapOf("level.dat" to "data")): Path {
        val dir = Files.createDirectories(gameDir().resolve("saves").resolve(name))
        files.forEach { (relative, content) ->
            val file = dir.resolve(relative)
            Files.createDirectories(file.parent)
            Files.writeString(file, content, StandardCharsets.UTF_8)
        }
        // The timestamp comes from level.dat, which the launcher never parses.
        Files.writeString(dir.resolve("level.dat"), "nbt-bytes", StandardCharsets.UTF_8)
        return dir
    }

    private fun service() = WorldService(backupsRoot = temp.resolve("backups"))

    @Test
    fun `listWorlds finds world directories and skips loose files`() {
        world("Survival")
        world("Creative")
        Files.writeString(gameDir().resolve("saves").resolve("stray.txt"), "x")

        val worlds = service().listWorlds(gameDir())
        assertEquals(setOf("Survival", "Creative"), worlds.map { it.dir.fileName.toString() }.toSet())
    }

    @Test
    fun `listWorlds on a missing saves folder is empty, not an error`() {
        assertTrue(service().listWorlds(temp.resolve("nothing")).isEmpty())
    }

    @Test
    fun `a world name from levelname-txt overrides the directory name`() {
        val dir = world("world1")
        Files.writeString(dir.resolve("levelname.txt"), "Мой мир\n")

        val info = service().listWorlds(gameDir()).single()
        assertEquals("Мой мир", info.name)
    }

    @Test
    fun `sizeBytes counts nested files`() {
        world("Deep", mapOf("region/r.0.0.mca" to "x".repeat(100), "data/a.dat" to "y".repeat(50)))
        val info = service().listWorlds(gameDir()).single()
        assertTrue(info.sizeBytes >= 150)
        assertTrue(info.hasPlayerData)
    }

    @Test
    fun `backup writes a timestamped zip next to the instance`() {
        val dir = world("Survival", mapOf("region/r.0.0.mca" to "region"))
        val archive = service().backup("My Instance", service().listWorlds(gameDir()).single())

        assertTrue(Files.isRegularFile(archive))
        assertTrue(archive.fileName.toString().startsWith("Survival-"))
        assertTrue(archive.fileName.toString().endsWith(".zip"))
        assertTrue(archive.parent.fileName.toString().contains("My_Instance") || archive.parent.toString().contains("My_Instance"))

        java.util.zip.ZipFile(archive.toFile()).use { zip ->
            val names = zip.entries().toList().map { it.name }
            // The world directory is the zip root, so restore can recover the world name.
            assertTrue(names.any { it == "Survival/level.dat" }, names.toString())
            assertTrue(names.any { it == "Survival/region/r.0.0.mca" }, names.toString())
        }
    }

    @Test
    fun `backup prunes to the requested number of archives`() {
        val dir = world("Survival")
        val service = service()
        val info = service.listWorlds(gameDir()).single()

        // Distinct timestamps: the archive name is second-granular, so wait a moment between runs.
        val archives = (1..4).map {
            val archive = service.backup("Inst", info, keep = 2)
            Thread.sleep(1100)
            archive
        }
        val kept = service.backups("Inst")
        assertTrue(kept.size <= 2, "kept ${kept.size} archives: $kept")
        // The newest one always survives.
        assertTrue(kept.contains(archives.last()))
    }

    @Test
    fun `restore extracts back into saves`() {
        world("Survival", mapOf("region/r.0.0.mca" to "region-bytes"))
        val service = service()
        val archive = service.backup("Inst", service.listWorlds(gameDir()).single())

        // Remove the original, then restore.
        temp.resolve("instance").toFile().deleteRecursively()
        val restored = service.restore(archive, gameDir(), overwrite = false)

        assertEquals("Survival", restored.fileName.toString())
        assertEquals("region-bytes", Files.readString(restored.resolve("region/r.0.0.mca")))
    }

    @Test
    fun `restore refuses traversal entries`() {
        val archive = temp.resolve("evil.zip")
        ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            zip.putNextEntry(ZipEntry("world/../../escape.txt"))
            zip.write("pwned".toByteArray())
            zip.closeEntry()
        }
        assertThrows(IllegalStateException::class.java) {
            service().restore(archive, gameDir(), overwrite = false)
        }
        assertFalse(Files.exists(temp.resolve("escape.txt")))
    }

    @Test
    fun `restore without overwrite refuses an existing world`() {
        world("Survival")
        val service = service()
        val archive = service.backup("Inst", service.listWorlds(gameDir()).single())

        assertThrows(IllegalStateException::class.java) {
            service.restore(archive, gameDir(), overwrite = false)
        }
    }

    @Test
    fun `restore with overwrite renames the old world instead of deleting it`() {
        world("Survival", mapOf("level.dat" to "old"))
        val service = service()
        val archive = service.backup("Inst", service.listWorlds(gameDir()).single())

        // Change the file in the archive source by restoring with overwrite.
        val restored = service.restore(archive, gameDir(), overwrite = true)
        val siblings = Files.list(gameDir().resolve("saves")).use { it.toList() }
        assertTrue(siblings.any { it.fileName.toString().startsWith("Survival.backup-") }, siblings.toString())
        assertTrue(Files.isRegularFile(restored.resolve("level.dat")))
    }

    @Test
    fun `backup keeps at least one archive`() {
        val dir = world("Survival")
        val service = service()
        val info = service.listWorlds(gameDir()).single()
        assertThrows(IllegalArgumentException::class.java) { service.backup("Inst", info, keep = 0) }
    }

    @Test
    fun `an empty archive is refused on restore`() {
        val archive = temp.resolve("empty.zip")
        ZipOutputStream(Files.newOutputStream(archive)).use { }
        assertThrows(IllegalStateException::class.java) {
            service().restore(archive, gameDir(), overwrite = false)
        }
    }

    @Test
    fun `backupsForWorld filters and prunes per world without deleting other worlds`() {
        world("Alpha")
        world("Beta")
        val service = service()
        val worlds = service.listWorlds(gameDir()).associateBy { it.name }

        val alpha1 = service.backup("Inst", worlds.getValue("Alpha"), keep = 1)
        val beta1 = service.backup("Inst", worlds.getValue("Beta"), keep = 1)
        Thread.sleep(1100)
        val beta2 = service.backup("Inst", worlds.getValue("Beta"), keep = 1)

        assertEquals(listOf(alpha1), service.backupsForWorld("Inst", "Alpha"))
        assertEquals(listOf(beta2), service.backupsForWorld("Inst", "Beta"))
        assertFalse(service.backupsForWorld("Inst", "Beta").contains(beta1))
    }
}