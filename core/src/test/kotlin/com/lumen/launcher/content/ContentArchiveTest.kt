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

/**
 * The install-routing rules that decide whether a downloaded artifact ever becomes visible to the
 * game. A shader written to `mods/` or named `.jar` is invisible without any error, so these are
 * the regressions worth pinning down.
 */
class ContentArchiveTest {

    @TempDir
    lateinit var temp: Path

    @Test
    fun `each type installs into the folder the game reads`() {
        assertEquals("mods", ContentArchive.directoryName(ContentType.MOD))
        assertEquals("shaderpacks", ContentArchive.directoryName(ContentType.SHADER))
        assertEquals("resourcepacks", ContentArchive.directoryName(ContentType.RESOURCEPACK))
    }

    @Test
    fun `a shaders jar name becomes a zip`() {
        val shader = ContentArchive.normaliseFileName("ComplementaryUnbound_r5.3.jar", ContentType.SHADER)
        assertEquals("ComplementaryUnbound_r5.3.zip", shader)

        val pack = ContentArchive.normaliseFileName("resourcepack-1.0.jar", ContentType.RESOURCEPACK)
        assertEquals("resourcepack-1.0.zip", pack)

        val mod = ContentArchive.normaliseFileName("sodium-1.21.jar", ContentType.MOD)
        assertEquals("sodium-1.21.jar", mod)
    }

    @Test
    fun `a correct extension is left alone and a path prefix is stripped`() {
        val raw = "some/untrusted/path/Iris-1.6.4.zip"
        assertEquals("Iris-1.6.4.zip", ContentArchive.normaliseFileName(raw, ContentType.SHADER))
    }

    @Test
    fun `a shader zip with a shaders directory is accepted`() {
        val file = temp.resolve("shader.zip")
        zip(file, "shaders/composite.fsh" to "void main() {}", "shaders/final.fsh" to "void main() {}")
        assertNull(ContentArchive.inspect(file, ContentType.SHADER))
    }

    @Test
    fun `a zip with no shaders directory is rejected as a shader`() {
        val file = temp.resolve("not-a-shader.zip")
        zip(file, "pack.mcmeta" to """{"pack":{}}""", "assets/x.txt" to "hi")
        val reason = ContentArchive.inspect(file, ContentType.SHADER)
        assertTrue(reason?.contains("shaders") == true, "expected a shader-specific reason, got $reason")
    }

    @Test
    fun `a resource pack needs a manifest at the root`() {
        val good = temp.resolve("pack.zip")
        zip(good, "pack.mcmeta" to """{"pack":{"pack_format":15,"description":"x"}}""", "assets/x.txt" to "hi")
        assertNull(ContentArchive.inspect(good, ContentType.RESOURCEPACK))

        val nested = temp.resolve("nested.zip")
        zip(nested, "pack/pack.mcmeta" to """{"pack":{}}""")
        assertTrue(ContentArchive.inspect(nested, ContentType.RESOURCEPACK)?.contains("pack.mcmeta") == true)
    }

    @Test
    fun `pack format is read from a pack manifest`() {
        val file = temp.resolve("pack.zip")
        zip(file, "pack.mcmeta" to """{"pack":{"pack_format":26,"description":"test"}}""")
        assertEquals(26, ContentArchive.packFormatOf(file))
    }

    @Test
    fun `a random file is rejected for every content type`() {
        val file = temp.resolve("junk.jar")
        Files.writeString(file, "this is not a zip")
        for (type in ContentType.entries) {
            assertFalse(ContentArchive.inspect(file, type) == null,
                "$type must not be accepted as an unreadable archive")
        }
    }

    /** Small helper: build a zip from (entry name, text) pairs. */
    private fun zip(path: Path, vararg entries: Pair<String, String>) {
        ZipOutputStream(Files.newOutputStream(path)).use { out ->
            for ((name, text) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray(Charsets.UTF_8))
                out.closeEntry()
            }
        }
    }
}
