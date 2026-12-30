package com.lumen.launcher.web

import com.lumen.launcher.mods.ModProjectType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Tests for URL recognition, archive classification and temporary-download filtering. */
class WebContentTest {

    @TempDir
    lateinit var tempDir: Path

    private fun archive(name: String, entries: List<String>): Path {
        val file = tempDir.resolve(name)
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            entries.forEach { entry ->
                zip.putNextEntry(ZipEntry(entry))
                zip.write("content".toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `modrinth project pages map to their content type`() {
        val cases = mapOf(
            "https://modrinth.com/mod/sodium" to ModProjectType.MOD,
            "https://modrinth.com/shader/iris-shaders/" to ModProjectType.SHADER,
            "https://modrinth.com/resourcepack/faithful?version=1.21" to ModProjectType.RESOURCEPACK,
            "https://modrinth.com/datapack/vanilla-tweaks" to ModProjectType.DATAPACK,
            "https://modrinth.com/modpack/fabulously-optimized" to ModProjectType.MOD,
        )
        cases.forEach { (url, expected) ->
            val parsed = WebContentUrlParser.parse(url)
            assertTrue(parsed is WebContentUrl.ModrinthProject, url)
            assertEquals(expected, (parsed as WebContentUrl.ModrinthProject).type, url)
        }
        assertEquals(
            "sodium",
            (WebContentUrlParser.parse("https://modrinth.com/mod/sodium") as WebContentUrl.ModrinthProject).slugOrId,
        )
    }

    @Test
    fun `curseforge project pages map to their content type`() {
        val cases = mapOf(
            "https://www.curseforge.com/minecraft/mc-mods/jei" to ModProjectType.MOD,
            "https://www.curseforge.com/minecraft/shaders/complementary" to ModProjectType.SHADER,
            "https://www.curseforge.com/minecraft/texture-packs/faithful" to ModProjectType.RESOURCEPACK,
            "https://www.curseforge.com/minecraft/data-packs/terrain" to ModProjectType.DATAPACK,
            "https://curseforge.com/minecraft/modpacks/all-the-mods-10" to ModProjectType.MOD,
        )
        cases.forEach { (url, expected) ->
            val parsed = WebContentUrlParser.parse(url)
            assertTrue(parsed is WebContentUrl.CurseForgeProject, url)
            assertEquals(expected, (parsed as WebContentUrl.CurseForgeProject).type, url)
        }
        assertEquals(
            "jei",
            (WebContentUrlParser.parse("https://www.curseforge.com/minecraft/mc-mods/jei")
                as WebContentUrl.CurseForgeProject).slugOrId,
        )
    }

    @Test
    fun `direct file links are recognised and bad or untrusted links rejected`() {
        val direct = WebContentUrlParser.parse("https://cdn.modrinth.com/data/AANobbMI/versions/1/sodium-1.21.jar?token=1")
        assertTrue(direct is WebContentUrl.DirectFile)
        assertEquals("sodium-1.21.jar", (direct as WebContentUrl.DirectFile).fileName)
        assertTrue(WebContentUrlParser.hasDirectExtension("pack.MRPACK"))
        assertFalse(WebContentUrlParser.hasDirectExtension("readme.txt"))

        listOf(
            "not a url",
            "ftp://example.com/mod.jar",
            "file:///C:/Windows/System32/cmd.exe.jar",
            "http://cdn.modrinth.com/data/x/mod.jar",
            "https://cdn.example.com/files/sodium-1.21.jar",
            "https://127.0.0.1/mod.jar",
            "https://localhost/mod.jar",
            "https://10.0.0.1/mod.jar",
            "https://172.16.0.1/mod.jar",
            "https://192.168.1.1/mod.jar",
            "https://169.254.169.254/latest/meta-data/mod.jar",
            "https://cdn.modrinth.com/data/CON.jar",
            "https://example.com/about",
            "https://modrinth.com/mod/",
            "https://www.curseforge.com/minecraft/mc-mods/",
        ).forEach { url ->
            val error = assertThrows(WebInstallException::class.java) { WebContentUrlParser.parse(url) }
            assertEquals(WebInstallErrorCode.BAD_URL, error.errorCode, url)
        }
    }

    @Test
    fun `forge jar with only META-INF mods toml is classified as mod jar`() {
        assertEquals(
            WebContentKind.MOD_JAR,
            WebContentClassifier.classify(archive("forge-only.jar", listOf("META-INF/mods.toml"))),
        )
        assertEquals(
            WebContentKind.MOD_JAR,
            WebContentClassifier.classify(archive("neoforge-only.jar", listOf("META-INF/neoforge.mods.toml"))),
        )
    }

    @Test
    fun `mod jars are classified by their mod metadata`() {
        assertEquals(
            WebContentKind.MOD_JAR,
            WebContentClassifier.classify(archive("fabric.jar", listOf("fabric.mod.json", "com/example/Mod.class"))),
        )
        assertEquals(
            WebContentKind.MOD_JAR,
            WebContentClassifier.classify(archive("forge.jar", listOf("META-INF/mods.toml", "com/example/Mod.class"))),
        )
        assertEquals(
            WebContentKind.MOD_JAR,
            WebContentClassifier.classify(
                archive("neoforge.jar", listOf("neoforge.mods.toml", "META-INF/MANIFEST.MF")),
            ),
        )
        assertEquals("mods", WebContentKind.MOD_JAR.directoryName)
        assertEquals("shaderpacks", WebContentKind.SHADER_ZIP.directoryName)
        assertEquals("resourcepacks", WebContentKind.RESOURCEPACK_ZIP.directoryName)
    }

    @Test
    fun `zip archives are classified into shaderpacks and resourcepacks`() {
        assertEquals(
            WebContentKind.SHADER_ZIP,
            WebContentClassifier.classify(archive("shaders.zip", listOf("shaders/composite.fsh"))),
        )
        assertEquals(
            WebContentKind.RESOURCEPACK_ZIP,
            WebContentClassifier.classify(archive("pack.zip", listOf("pack.mcmeta", "assets/minecraft/textures/a.png"))),
        )
        assertEquals(
            WebContentKind.DATAPACK_ZIP,
            WebContentClassifier.classify(archive("datapack.zip", listOf("pack.mcmeta", "data/minecraft/tags/a.json"))),
        )
        assertEquals(
            WebContentKind.MRPACK,
            WebContentClassifier.classify(archive("instance.mrpack", listOf("modrinth.index.json"))),
        )
        assertEquals(null, WebContentClassifier.classify(archive("random.zip", listOf("readme.txt"))))
    }

    @Test
    fun `temporary browser downloads are ignored until complete`() {
        listOf("mod.jar.crdownload", "mod.jar.part", "mod.jar.tmp", "pack.zip.download").forEach {
            assertTrue(WebContentClassifier.isTemporaryDownload(it), it)
            assertFalse(WebContentClassifier.hasInstallableExtension(it), it)
        }
        assertTrue(WebContentClassifier.hasInstallableExtension("mod.jar"))
        assertTrue(WebContentClassifier.hasInstallableExtension("shaders.zip"))
        assertTrue(WebContentClassifier.hasInstallableExtension("pack.mrpack"))
    }
}
