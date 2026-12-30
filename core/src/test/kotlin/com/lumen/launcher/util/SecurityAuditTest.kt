package com.lumen.launcher.util

import com.lumen.launcher.auth.SkinService
import com.lumen.launcher.cloud.LumenShareService
import com.lumen.launcher.launch.NativesExtractor
import com.lumen.launcher.mods.ModFileName
import com.lumen.launcher.rpc.DiscordRpc
import com.lumen.launcher.updater.ChecksumsParser
import com.lumen.launcher.updater.LauncherUpdater
import com.lumen.launcher.updater.ReleaseManifest
import com.lumen.launcher.updater.UpdateStage
import com.lumen.launcher.versions.Library
import com.lumen.launcher.versions.RuleEvaluator
import com.lumen.launcher.web.DownloadsWatcher
import com.lumen.launcher.worlds.WorldService
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Security regression tests covering Zip Slip, SSRF, IPC bounds, redaction, skins, and updates. */
class SecurityAuditTest {

    @Test
    fun `SafePaths rejects traversal, absolute paths, drive prefixes, and Windows device names`(@TempDir dir: Path) {
        val malicious = listOf(
            "../../evil.dll",
            "..\\..\\evil.dll",
            "/etc/passwd",
            "\\Windows\\System32\\evil.dll",
            "C:/Windows/evil.dll",
            "C:\\Windows\\evil.dll",
            "mods/CON.jar",
            "NUL",
            "AUX.txt",
            "PRN.dat",
            "COM1.dll",
            "LPT9.jar",
            "mods/trailing.",
            "mods/trailing ",
            "mods/bad\u0000name.jar",
            ".",
            "..",
            "",
        )
        for (entry in malicious) {
            assertThrows(SecurityException::class.java, { SafePaths.resolveUnder(dir, entry) }, "Expected rejection: $entry")
            assertFalse(SafePaths.isSafeRelativePath(entry), "Expected unsafe: $entry")
        }

        val ok = SafePaths.resolveUnder(dir, "mods/sub/sodium-0.6.0.jar")
        assertTrue(ok.startsWith(dir.toAbsolutePath().normalize()))
        assertEquals("sodium-0.6.0.jar", ok.fileName.toString())

        assertThrows(SecurityException::class.java) { SafePaths.resolveLeafFile(dir, "sub/file.jar") }
        assertThrows(SecurityException::class.java) { SafePaths.resolveLeafFile(dir, "CON.jar") }
        assertEquals(dir.toAbsolutePath().normalize().resolve("clean.jar"), SafePaths.resolveLeafFile(dir, "clean.jar"))
    }

    @Test
    fun `NativesExtractor blocks Zip Slip and Windows reserved names without writing outside natives`(@TempDir dir: Path) {
        val librariesRoot = dir.resolve("libraries")
        val nativesDir = dir.resolve("natives")
        val jarPath = librariesRoot.resolve("org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-windows.jar")
        Files.createDirectories(jarPath.parent)

        ZipOutputStream(Files.newOutputStream(jarPath)).use { zip ->
            zip.putNextEntry(ZipEntry("../../evil.dll"))
            zip.write("pwned".toByteArray())
            zip.closeEntry()
        }

        val lib = Library(
            name = "org.lwjgl:lwjgl:3.3.3",
            natives = mapOf("windows" to "natives-windows"),
        )
        val env = RuleEvaluator.Environment(osName = "windows", osArch = "x64", osVersion = "10.0")

        assertThrows(IOException::class.java) {
            NativesExtractor.extract(listOf(lib), librariesRoot, nativesDir, env)
        }
        assertFalse(Files.exists(dir.resolve("evil.dll")), "Zip Slip payload must not exist outside nativesDir")

        // Windows reserved device name inside native jar must also be blocked.
        ZipOutputStream(Files.newOutputStream(jarPath)).use { zip ->
            zip.putNextEntry(ZipEntry("CON.dll"))
            zip.write("device".toByteArray())
            zip.closeEntry()
        }
        assertThrows(IOException::class.java) {
            NativesExtractor.extract(listOf(lib), librariesRoot, nativesDir, env)
        }
    }

    @Test
    fun `WorldService restore rejects Zip Slip, drive-letter paths, and Windows device names`(@TempDir dir: Path) {
        val worlds = WorldService(dir.resolve("backups"))
        val gameDir = dir.resolve("instance")

        fun writeZip(name: String, entryName: String): Path {
            val archive = dir.resolve(name)
            ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write("payload".toByteArray())
                zip.closeEntry()
            }
            return archive
        }

        listOf(
            writeZip("slip.zip", "world/../../evil.dll"),
            writeZip("abs.zip", "/world/level.dat"),
            writeZip("drive.zip", "C:/Windows/evil.dat"),
            writeZip("device.zip", "world/CON.dat"),
            writeZip("root-device.zip", "NUL/level.dat"),
        ).forEach { archive ->
            assertThrows(IllegalStateException::class.java, {
                worlds.restore(archive, gameDir, overwrite = true)
            }, "Expected restore rejection for ${archive.fileName}")
        }
        assertFalse(Files.exists(dir.resolve("evil.dll")))
    }

    @Test
    fun `UrlSafety blocks file scheme, plaintext HTTP, loopback, private subnets, metadata IP, and untrusted hosts`() {
        val allowedContent = listOf(
            "https://cdn.modrinth.com/data/AANobbMI/versions/1/sodium.jar",
            "https://mediafilez.forgecdn.net/files/1234/567/jei.jar",
            "https://piston-data.mojang.com/v1/objects/abc/client.jar",
            "https://github.com/LumenStudio/LumenLauncher/releases/download/v1.0.6/mod.jar",
            "https://objects.githubusercontent.com/github-production-release-asset/file.jar",
        )
        for (url in allowedContent) {
            assertTrue(UrlSafety.isTrustedContentUrl(url), "Should allow: $url")
        }

        val blockedContent = listOf(
            "http://cdn.modrinth.com/data/1/mod.jar",
            "file:///C:/Windows/System32/cmd.exe",
            "file://localhost/etc/passwd",
            "javascript:alert(1)",
            "ms-msdt:/id PCWDiagnostic",
            "https://localhost/mod.jar",
            "https://127.0.0.1/mod.jar",
            "https://0.0.0.0/mod.jar",
            "https://10.0.0.5/mod.jar",
            "https://172.16.0.1/mod.jar",
            "https://172.31.255.254/mod.jar",
            "https://192.168.1.10/mod.jar",
            "https://169.254.169.254/latest/meta-data/",
            "https://[::1]/mod.jar",
            "https://[::ffff:127.0.0.1]/mod.jar",
            "https://2130706433/mod.jar",
            "https://0x7f000001/mod.jar",
            "https://cdn.modrinth.com@evil.com/mod.jar",
            "https://evil.com/mod.jar",
        )
        for (url in blockedContent) {
            assertFalse(UrlSafety.isTrustedContentUrl(url), "Should block: $url")
        }

        // Browser scheme validation allows only http/https with clean host and no credentials.
        assertTrue(UrlSafety.isSafeBrowserUrl("https://github.com/LumenStudio/LumenLauncher"))
        assertTrue(UrlSafety.isSafeBrowserUrl("http://example.com/help"))
        assertFalse(UrlSafety.isSafeBrowserUrl("file:///C:/Windows/calc.exe"))
        assertFalse(UrlSafety.isSafeBrowserUrl("ms-msdt:/id PCWDiagnostic"))
        assertFalse(UrlSafety.isSafeBrowserUrl("javascript:alert(1)"))
        assertFalse(UrlSafety.isSafeBrowserUrl("https://user:pass@example.com/"))
    }

    @Test
    fun `LauncherUpdater rejects non-GitHub hosts and deletes stale part when required checksum is missing`(@TempDir dir: Path) {
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            val updater = LauncherUpdater(
                client = client,
                currentVersion = "1.0.6",
                downloadDir = dir,
                allowInsecureHttpForTests = false,
            )

            // Untrusted HTTPS host must be rejected even though it uses HTTPS.
            val untrusted = ReleaseManifest(
                version = "1.0.7",
                url = "https://evil.example.com/Lumen.Launcher-1.0.7.msi",
                sha256 = "a".repeat(64),
                assetName = "Lumen.Launcher-1.0.7.msi",
                checksumRequired = true,
            )
            val untrustedEvents = runBlocking { updater.download(untrusted).toList() }
            assertEquals(UpdateStage.FAILED, untrustedEvents.last().stage)

            // Plain HTTP GitHub URL must be rejected.
            val plaintext = untrusted.copy(url = "http://github.com/LumenStudio/LumenLauncher/releases/download/v1.0.7/Lumen.msi")
            val httpEvents = runBlocking { updater.download(plaintext).toList() }
            assertEquals(UpdateStage.FAILED, httpEvents.last().stage)

            // Missing SHA-256 when checksumRequired=true must fail and clean up any pre-existing .part file.
            val missingHash = ReleaseManifest(
                version = "1.0.7",
                url = "https://github.com/LumenStudio/LumenLauncher/releases/download/v1.0.7/Lumen.Launcher-1.0.7.msi",
                sha256 = "",
                assetName = "Lumen.Launcher-1.0.7.msi",
                checksumRequired = true,
            )
            val stalePart = Files2.partFile(updater.installerPath(missingHash))
            Files.createDirectories(stalePart.parent)
            Files.writeString(stalePart, "stale")
            val missingHashEvents = runBlocking { updater.download(missingHash).toList() }
            assertEquals(UpdateStage.FAILED, missingHashEvents.last().stage)
            assertFalse(Files.exists(stalePart), "Stale .part file must be deleted on integrity error")
        } finally {
            client.close()
        }
    }

    @Test
    fun `SkinService blocks untrusted texture URLs and traversal keys`(@TempDir dir: Path) {
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            val service = SkinService(client, cacheDir = dir.resolve("cache"), skinsDir = dir.resolve("skins"))
            assertNull(runBlocking { service.downloadTexture("file:///C:/Windows/win.ini", "k1") })
            assertNull(runBlocking { service.downloadTexture("http://127.0.0.1:8080/skin.png", "k2") })
            assertNull(runBlocking { service.downloadTexture("https://evil.example.com/skin.png", "k3") })

            val safeKey = SkinService.sanitizeKey("../../CON")
            assertFalse(safeKey.contains(".."))
            assertFalse(SafePaths.isWindowsReservedName(safeKey))
        } finally {
            client.close()
        }
    }

    @Test
    fun `LumenShareService and ModFileName reject traversal and reserved Windows filenames`() {
        assertNull(LumenShareService.sanitizeLeafFileName("../../evil.jar"))
        assertNull(LumenShareService.sanitizeLeafFileName("CON.jar"))
        assertNull(LumenShareService.sanitizeLeafFileName("NUL"))
        assertNull(LumenShareService.sanitizeLeafFileName("bad\u0000.jar"))
        assertEquals("sodium-0.6.0.jar", LumenShareService.sanitizeLeafFileName("mods/sodium-0.6.0.jar"))

        assertFalse(ModFileName.isValid("../../evil.jar"))
        assertFalse(ModFileName.isValid("CON.jar"))
        assertFalse(ModFileName.isValid("mod.jar."))
        assertFalse(ModFileName.isValid("bad\u0007.jar"))
        assertTrue(ModFileName.isValid("sodium-0.6.0.jar"))

        assertNull(Sanitizers.versionId("1.21..evil"))
        assertNull(Sanitizers.versionId("CON"))
        assertNull(Sanitizers.fileName("CON.xml"))
        assertEquals("1.21.4-fabric", Sanitizers.versionId("1.21.4-fabric"))
    }

    @Test
    fun `DiscordRpc decodeFrame enforces MAX_FRAME and connect handles absent pipe without IllegalThreadStateException`() {
        val oversizedHeader = ByteBuffer.allocate(DiscordRpc.HEADER_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(DiscordRpc.opFrame)
            .putInt(DiscordRpc.MAX_FRAME + 1)
            .array()
        assertThrows(IllegalArgumentException::class.java) {
            DiscordRpc.decodeFrame(oversizedHeader)
        }

        // Regression test: previously tryOpen() called opener.start() on an already-started thread.
        val rpc = DiscordRpc("123456789012345678")
        try {
            // Never throws regardless of whether Discord is installed or absent.
            rpc.connect()
        } finally {
            rpc.close()
        }
    }

    @Test
    fun `DownloadsWatcher ignores traversal and reserved filenames`(@TempDir dir: Path) {
        var detected = 0
        val watcher = DownloadsWatcher(downloadsDir = dir, onDetected = { detected++ }, settleDelayMillis = 50L)
        try {
            watcher.consider("../../evil.jar")
            watcher.consider("CON.jar")
            watcher.consider("NUL.zip")
            assertEquals(0, detected)
        } finally {
            watcher.close()
        }
    }

    @Test
    fun `ChecksumsParser normalizes space and dot variants for 1_0_6 release artifacts`() {
        val msiHash = "a".repeat(64)
        val exeHash = "b".repeat(64)
        val manifest = """
            $msiHash  Lumen.Launcher-1.0.6.msi
            $exeHash  Lumen.Launcher-1.0.6.exe
        """.trimIndent()
        assertEquals(msiHash, ChecksumsParser.findHash(manifest, "Lumen Launcher-1.0.6.msi"))
        assertEquals(msiHash, ChecksumsParser.findHash(manifest, "Lumen.Launcher-1.0.6.msi"))
        assertEquals(exeHash, ChecksumsParser.findHash(manifest, "Lumen Launcher-1.0.6.exe"))
        assertEquals(exeHash, ChecksumsParser.findHash(manifest, "Lumen.Launcher-1.0.6.exe"))
    }
}
