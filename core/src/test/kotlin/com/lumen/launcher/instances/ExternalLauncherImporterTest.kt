package com.lumen.launcher.instances

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Database
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.LumenException
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExternalLauncherImporterTest {

    private fun writeZip(path: Path, vararg entries: Pair<String, ByteArray>) {
        Files.createDirectories(path.parent)
        ZipOutputStream(Files.newOutputStream(path)).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun zipBytes(vararg entries: Pair<String, String>): ByteArray =
        ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zip ->
                for ((name, text) in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray(StandardCharsets.UTF_8))
                    zip.closeEntry()
                }
            }
            out.toByteArray()
        }

    @Test
    fun `isForbiddenSecretPath blocks account, credential, token, and private key files at any depth`() {
        val blocked = listOf(
            "launcher_accounts.json",
            "launcher_accounts_microsoft_store.json",
            "accounts.json",
            "accounts.dat",
            "credentials.json",
            "credentials_v2.bin",
            "config/credentials.txt",
            "mods/my_signing.key",
            "config/cert.pem",
            "usercache.json",
            "usernamecache.json",
            "app.db",
            "app.db-wal",
            "TLauncherProfiles.json",
            "config/oauth_token.json",
            "config/refresh_token.dat",
            ".ssh/id_rsa",
            "tokens/session.txt",
            "instance.json",
        )
        for (path in blocked) {
            assertTrue(
                ExternalLauncherImporter.isForbiddenSecretPath(path),
                "Expected secret path to be blocked: $path",
            )
        }

        val allowed = listOf(
            "mods/sodium-0.6.0.jar",
            "mods/fabric-api.jar.disabled",
            "config/sodium-options.json",
            "defaultconfigs/create-server.toml",
            "saves/Survival/level.dat",
            "resourcepacks/StayTrue.zip",
            "shaderpacks/Complementary.zip",
            "options.txt",
            "servers.dat",
        )
        for (path in allowed) {
            assertFalse(
                ExternalLauncherImporter.isForbiddenSecretPath(path),
                "Expected normal game file to be allowed: $path",
            )
        }
    }

    @Test
    fun `auto-discovery detects Official, Prism, Modrinth App, and TLauncher profiles in read-only mode`(@TempDir dir: Path) {
        val fakeAppData = Files.createDirectories(dir.resolve("Roaming"))
        val instancesRoot = Files.createDirectories(dir.resolve("lumen-instances"))

        // 1. Official Launcher
        val dotMc = Files.createDirectories(fakeAppData.resolve(".minecraft"))
        Files.createDirectories(dotMc.resolve("mods"))
        Files.write(dotMc.resolve("mods/official-mod.jar"), zipBytes("fabric.mod.json" to """{"id":"off"}"""))
        Files.writeString(
            dotMc.resolve("launcher_profiles.json"),
            """
            {
              "profiles": {
                "fabric121": {
                  "name": "My Official Fabric",
                  "type": "custom",
                  "lastVersionId": "fabric-loader-0.16.9-1.21.4"
                }
              }
            }
            """.trimIndent(),
        )

        // 2. Prism Launcher
        val prismInst = Files.createDirectories(fakeAppData.resolve("PrismLauncher/instances/CreatePack"))
        val prismGame = Files.createDirectories(prismInst.resolve(".minecraft"))
        Files.createDirectories(prismGame.resolve("mods"))
        Files.write(prismGame.resolve("mods/create.jar"), zipBytes("META-INF/mods.toml" to "modId=\"create\""))
        Files.writeString(prismInst.resolve("instance.cfg"), "name=Prism Create Pack\nInstanceType=OneSix\n")
        Files.writeString(
            prismInst.resolve("mmc-pack.json"),
            """
            {
              "components": [
                { "uid": "net.minecraft", "version": "1.20.1" },
                { "uid": "net.minecraftforge", "version": "47.3.0" }
              ]
            }
            """.trimIndent(),
        )

        // 3. Modrinth App
        val mrProfile = Files.createDirectories(fakeAppData.resolve("ModrinthApp/profiles/FabulouslyOptimized"))
        Files.createDirectories(mrProfile.resolve("mods"))
        Files.write(mrProfile.resolve("mods/sodium.jar"), zipBytes("fabric.mod.json" to """{"id":"sodium"}"""))
        Files.writeString(
            mrProfile.resolve("profile.json"),
            """
            {
              "name": "Fabulously Optimized",
              "game_version": "1.21.1",
              "loader": "fabric",
              "loader_version": "0.16.5"
            }
            """.trimIndent(),
        )

        // 4. TLauncher
        val tlVer = Files.createDirectories(dotMc.resolve("versions/Forge 1.19.2"))
        Files.createDirectories(tlVer.resolve("mods"))
        Files.write(tlVer.resolve("mods/jei.jar"), zipBytes("META-INF/mods.toml" to "modId=\"jei\""))
        Files.writeString(
            tlVer.resolve("Forge 1.19.2.json"),
            """{"id":"Forge 1.19.2","inheritsFrom":"1.19.2"}""",
        )

        val db = Database.openInMemory()
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            val instanceService = InstanceService(db, instancesRoot)
            val importer = ExternalLauncherImporter(instanceService, Downloader(client))

            val profiles = runBlocking { importer.discover(fakeAppData) }
            val bySource = profiles.associateBy { it.source }

            val official = bySource[ExternalLauncherKind.OFFICIAL]
            assertEquals("My Official Fabric", official?.name)
            assertEquals("1.21.4", official?.gameVersion)
            assertEquals(LoaderKind.FABRIC, official?.loaderKind)
            assertEquals("0.16.9", official?.loaderVersion)

            val prism = bySource[ExternalLauncherKind.PRISM_MULTIMC]
            assertEquals("Prism Create Pack", prism?.name)
            assertEquals("1.20.1", prism?.gameVersion)
            assertEquals(LoaderKind.FORGE, prism?.loaderKind)
            assertEquals("47.3.0", prism?.loaderVersion)
            assertEquals(prismGame.toAbsolutePath().normalize(), prism?.gameDir)

            val modrinth = bySource[ExternalLauncherKind.MODRINTH_APP]
            assertEquals("Fabulously Optimized", modrinth?.name)
            assertEquals("1.21.1", modrinth?.gameVersion)
            assertEquals(LoaderKind.FABRIC, modrinth?.loaderKind)
            assertEquals("0.16.5", modrinth?.loaderVersion)

            val tlauncher = bySource[ExternalLauncherKind.TLAUNCHER]
            assertEquals("Forge 1.19.2", tlauncher?.name)
            assertEquals("1.19.2", tlauncher?.gameVersion)
            assertEquals(LoaderKind.FORGE, tlauncher?.loaderKind)
            assertEquals(tlVer.toAbsolutePath().normalize(), tlauncher?.gameDir)
        } finally {
            client.close()
            db.close()
        }
    }

    @Test
    fun `directory import filters secrets, skips symlinks and junctions, respects options, and keeps source read-only`(@TempDir dir: Path) {
        val instancesRoot = Files.createDirectories(dir.resolve("instances"))
        val sourceProfile = Files.createDirectories(dir.resolve("external-prism"))
        val sourceGameDir = Files.createDirectories(sourceProfile.resolve(".minecraft"))
        val externalSecretDir = Files.createDirectories(dir.resolve("outside-secret"))
        Files.writeString(externalSecretDir.resolve("private.txt"), "top-secret-outside")

        Files.createDirectories(sourceGameDir.resolve("mods"))
        Files.createDirectories(sourceGameDir.resolve("config"))
        Files.createDirectories(sourceGameDir.resolve("saves/MyWorld"))
        Files.write(sourceGameDir.resolve("mods/sodium.jar"), zipBytes("fabric.mod.json" to """{"id":"sodium"}"""))
        Files.writeString(sourceGameDir.resolve("config/sodium.json"), """{"fps":true}""")
        Files.writeString(sourceGameDir.resolve("options.txt"), "fov:90")
        Files.writeString(sourceGameDir.resolve("saves/MyWorld/level.dat"), "world-data")

        // Plant forbidden secret files in root, config/, and mods/
        Files.writeString(sourceGameDir.resolve("launcher_accounts.json"), """{"accessToken":"secret"}""")
        Files.writeString(sourceGameDir.resolve("accounts.json"), """{"refresh":"secret"}""")
        Files.writeString(sourceGameDir.resolve("usercache.json"), """[{"name":"Steve"}]""")
        Files.writeString(sourceGameDir.resolve("config/credentials_backup.json"), """{"secret":true}""")
        Files.writeString(sourceGameDir.resolve("config/private.key"), "PRIVATE-KEY")
        Files.writeString(sourceGameDir.resolve("mods/oauth_token.json"), "token")

        // Plant an NTFS junction inside config/ pointing outside the source folder
        val junction = sourceGameDir.resolve("config/escaped-junction")
        val mklink = runCatching {
            ProcessBuilder("cmd.exe", "/c", "mklink", "/J", junction.toString(), externalSecretDir.toString())
                .redirectErrorStream(true)
                .start()
                .also { it.waitFor(5, TimeUnit.SECONDS) }
        }.getOrNull()
        val junctionCreated = mklink?.exitValue() == 0 && Files.exists(junction, LinkOption.NOFOLLOW_LINKS)

        val db = Database.openInMemory()
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            val instanceService = InstanceService(db, instancesRoot)
            val contentService = InstalledContentService(db)
            val importer = ExternalLauncherImporter(instanceService, Downloader(client), contentService)

            runBlocking {
                val discovered = importer.inspectFolder(sourceProfile)
                val events = importer.importProfile(
                    profile = discovered,
                    options = ExternalImportOptions(
                        importMods = true,
                        importConfig = true,
                        importSaves = false,
                        customName = "Imported Pack",
                    ),
                ).toList()
                val done = events.filterIsInstance<ExternalImportProgress.Done>().single().result
                val dest = done.instance.gameDir

                // Normal selected files were copied
                assertTrue(Files.isRegularFile(dest.resolve("mods/sodium.jar")))
                assertTrue(Files.isRegularFile(dest.resolve("config/sodium.json")))
                assertTrue(Files.isRegularFile(dest.resolve("options.txt")))
                // Saves were excluded
                assertFalse(Files.exists(dest.resolve("saves/MyWorld")))

                // Zero secret files copied anywhere
                assertFalse(Files.exists(dest.resolve("launcher_accounts.json")))
                assertFalse(Files.exists(dest.resolve("accounts.json")))
                assertFalse(Files.exists(dest.resolve("usercache.json")))
                assertFalse(Files.exists(dest.resolve("config/credentials_backup.json")))
                assertFalse(Files.exists(dest.resolve("config/private.key")))
                assertFalse(Files.exists(dest.resolve("mods/oauth_token.json")))
                assertTrue(done.skippedSecretFiles >= 3, "Expected secret files skipped, got ${done.skippedSecretFiles}")

                // NTFS junction was skipped
                if (junctionCreated) {
                    assertFalse(Files.exists(dest.resolve("config/escaped-junction"), LinkOption.NOFOLLOW_LINKS))
                    assertTrue(done.skippedSymlinks >= 1)
                }

                // Source launcher files remain completely intact (read-only guarantee)
                assertTrue(Files.isRegularFile(sourceGameDir.resolve("launcher_accounts.json")))
                assertTrue(Files.isRegularFile(sourceGameDir.resolve("mods/sodium.jar")))

                // InstalledContentService reconciled the imported mod
                assertEquals(1, contentService.load(done.instance, ContentType.MOD).size)
            }
        } finally {
            if (junctionCreated) runCatching { Files.deleteIfExists(junction) }
            client.close()
            db.close()
        }
    }

    @Test
    fun `archive import rejects Zip Slip, reserved Windows names, untrusted mrpack URLs, and oversize bombs`(@TempDir dir: Path) {
        val instancesRoot = Files.createDirectories(dir.resolve("instances"))
        val db = Database.openInMemory()
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            val instanceService = InstanceService(db, instancesRoot)
            val importer = ExternalLauncherImporter(
                instanceService = instanceService,
                downloader = Downloader(client),
                limits = ExternalImportLimits(
                    maxFileCount = 10,
                    maxTotalBytes = 1024L,
                    maxSingleFileBytes = 512L,
                ),
            )

            // 1. Zip Slip archive must be rejected and leave zero files outside instancesRoot
            val slipZip = dir.resolve("slip.zip")
            writeZip(slipZip, "../../escaped.dll" to "pwn".toByteArray())
            assertThrows(LumenException::class.java) {
                runBlocking { importer.inspectArchive(slipZip) }
            }
            assertFalse(Files.exists(dir.resolve("escaped.dll")))

            // 2. Windows reserved device name inside archive must be rejected
            val deviceZip = dir.resolve("device.zip")
            writeZip(deviceZip, "mods/CON.jar" to "device".toByteArray())
            assertThrows(LumenException::class.java) {
                runBlocking { importer.inspectArchive(deviceZip) }
            }

            // 3. Untrusted URL inside .mrpack must be rejected by UrlSafety
            val badMrpack = dir.resolve("evil.mrpack")
            val badIndex = """
                {
                  "name": "EvilPack",
                  "dependencies": { "minecraft": "1.21.4", "fabric-loader": "0.16.9" },
                  "files": [
                    {
                      "path": "mods/evil.jar",
                      "hashes": {},
                      "downloads": ["https://evil.example.com/evil.jar"],
                      "fileSize": 100
                    }
                  ]
                }
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            writeZip(badMrpack, "modrinth.index.json" to badIndex)
            assertThrows(LumenException::class.java) {
                runBlocking { importer.inspectArchive(badMrpack) }
            }

            // 4. Oversize decompressed entry (zip bomb guard) must abort and roll back the instance
            val bombZip = dir.resolve("bomb.zip")
            writeZip(bombZip, "config/huge.txt" to ByteArray(2048) { 'A'.code.toByte() })
            val bombProfile = runBlocking { importer.inspectArchive(bombZip) }
            val beforeCount = instanceService.list().size
            assertThrows(LumenException::class.java) {
                runBlocking {
                    importer.importProfile(bombProfile, ExternalImportOptions(importConfig = true)).toList()
                }
            }
            assertEquals(beforeCount, instanceService.list().size, "Rolled-back failed import must leave no DB row")

            // 5. Valid zip filters secret files inside overrides/
            val cleanZip = dir.resolve("clean.zip")
            writeZip(
                cleanZip,
                "config/mod.toml" to "ok=true".toByteArray(),
                "config/credentials.json" to "secret".toByteArray(),
                "accounts.json" to "secret".toByteArray(),
            )
            val cleanProfile = runBlocking { importer.inspectArchive(cleanZip) }
            val done = runBlocking {
                importer.importProfile(cleanProfile, ExternalImportOptions(importConfig = true)).toList()
            }.filterIsInstance<ExternalImportProgress.Done>().single().result
            assertTrue(Files.isRegularFile(done.instance.gameDir.resolve("config/mod.toml")))
            assertFalse(Files.exists(done.instance.gameDir.resolve("config/credentials.json")))
            assertFalse(Files.exists(done.instance.gameDir.resolve("accounts.json")))
            assertEquals(2, done.skippedSecretFiles)
        } finally {
            client.close()
            db.close()
        }
    }

    @Test
    fun `mrpack import downloads trusted mod files and extracts safe overrides`(@TempDir dir: Path) {
        val modBytes = zipBytes("fabric.mod.json" to """{"id":"demo"}""")
        val modSha1 = Hashes.sha1(modBytes)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/dl/demo.jar") { ex ->
            ex.sendResponseHeaders(200, modBytes.size.toLong())
            ex.responseBody.use { it.write(modBytes) }
        }
        server.start()

        val instancesRoot = Files.createDirectories(dir.resolve("instances"))
        val db = Database.openInMemory()
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            val mrpack = dir.resolve("valid.mrpack")
            val indexJson = """
                {
                  "name": "TrustedPack",
                  "dependencies": { "minecraft": "1.21.4", "fabric-loader": "0.16.9" },
                  "files": [
                    {
                      "path": "mods/demo-1.0.jar",
                      "hashes": { "sha1": "$modSha1" },
                      "downloads": ["http://127.0.0.1:$port/dl/demo.jar"],
                      "fileSize": ${modBytes.size}
                    }
                  ]
                }
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            writeZip(
                mrpack,
                "modrinth.index.json" to indexJson,
                "overrides/config/demo.json" to """{"enabled":true}""".toByteArray(),
                "overrides/launcher_accounts.json" to """{"secret":"nope"}""".toByteArray(),
            )

            val instanceService = InstanceService(db, instancesRoot)
            val importer = ExternalLauncherImporter(
                instanceService = instanceService,
                downloader = Downloader(client),
                allowLoopbackHttpForTests = true,
            )

            runBlocking {
                val profile = importer.inspectArchive(mrpack)
                assertEquals(ExternalLauncherKind.ARCHIVE_MRPACK, profile.source)
                assertEquals("TrustedPack", profile.name)
                assertEquals("1.21.4", profile.gameVersion)
                assertEquals(LoaderKind.FABRIC, profile.loaderKind)

                val done = importer.importProfile(
                    profile,
                    ExternalImportOptions(importMods = true, importConfig = true, importSaves = false),
                ).toList().filterIsInstance<ExternalImportProgress.Done>().single().result

                assertEquals(1, done.downloadedFiles)
                assertEquals(1, done.copiedFiles)
                assertEquals(1, done.skippedSecretFiles)
                assertTrue(Files.isRegularFile(done.instance.gameDir.resolve("mods/demo-1.0.jar")))
                assertTrue(Files.isRegularFile(done.instance.gameDir.resolve("config/demo.json")))
                assertFalse(Files.exists(done.instance.gameDir.resolve("launcher_accounts.json")))
            }
        } finally {
            client.close()
            db.close()
            server.stop(0)
        }
    }
}
