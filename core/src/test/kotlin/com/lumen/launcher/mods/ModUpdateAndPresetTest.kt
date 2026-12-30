package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Database
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.util.Hashes
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ModUpdateAndPresetTest {

    private fun withServer(
        handler: (HttpServer) -> Unit,
        block: suspend (baseUrl: String, client: HttpClient) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        handler(server)
        server.start()
        val client = HttpClient(OkHttp) { expectSuccess = false }
        try {
            runBlocking { block("http://127.0.0.1:${server.address.port}", client) }
        } finally {
            client.close()
            server.stop(0)
        }
    }

    @Test
    fun `isGenuineUpdate rejects same hashes and incompatible loader or version`() {
        val compatible = ModVersion(
            id = "v2",
            projectId = "proj-1",
            source = ModSource.MODRINTH,
            versionNumber = "2.0.0",
            gameVersions = listOf("1.21.4"),
            loaders = listOf(LoaderKind.FABRIC),
            downloadUrl = "https://example.invalid/mod-2.0.0.jar",
            fileName = "mod-2.0.0.jar",
            sha1 = "new-sha1",
            fileSize = 100L,
            dependencies = emptyList(),
            releaseChannel = "release",
            sha512 = "new-sha512",
        )
        assertTrue(ModUpdateService.isGenuineUpdate(compatible, "old-sha1", "old-sha512", "1.21.4", LoaderKind.FABRIC))
        assertFalse(ModUpdateService.isGenuineUpdate(compatible, "new-sha1", "old-sha512", "1.21.4", LoaderKind.FABRIC))
        assertFalse(ModUpdateService.isGenuineUpdate(compatible, "old-sha1", "new-sha512", "1.21.4", LoaderKind.FABRIC))
        assertFalse(ModUpdateService.isGenuineUpdate(compatible, "old-sha1", "old-sha512", "1.20.1", LoaderKind.FABRIC))
        assertFalse(ModUpdateService.isGenuineUpdate(compatible, "old-sha1", "old-sha512", "1.21.4", LoaderKind.FORGE))
    }

    @Test
    fun `checkUpdates finds outdated mod, skips up-to-date mod, backs up atomically, and rolls back`(@TempDir dir: Path) {
        val modsDir = Files.createDirectories(dir.resolve("mods"))
        val oldBytes = "sodium-old-jar-bytes".toByteArray(StandardCharsets.UTF_8)
        val newBytes = "sodium-new-jar-bytes-v2".toByteArray(StandardCharsets.UTF_8)
        val currentBytes = "lithium-current-jar".toByteArray(StandardCharsets.UTF_8)

        val oldFile = modsDir.resolve("sodium-0.5.0.jar")
        val currentFile = modsDir.resolve("lithium-0.14.0.jar.disabled")
        Files.write(oldFile, oldBytes)
        Files.write(currentFile, currentBytes)

        val oldSha512 = Hashes.sha512(oldBytes)
        val newSha1 = Hashes.sha1(newBytes)
        val newSha512 = Hashes.sha512(newBytes)
        val currentSha1 = Hashes.sha1(currentBytes)
        val currentSha512 = Hashes.sha512(currentBytes)

        val db = Database.openInMemory()
        try {
            val contentService = InstalledContentService(db)
            val instance = Instance(
                id = 1L,
                name = "Test",
                gameDir = dir,
                versionId = "fabric-loader-0.16.9-1.21.4",
                gameVersion = "1.21.4",
                loaderKind = LoaderKind.FABRIC,
                loaderVersion = "0.16.9",
                memoryMb = 4096,
                jvmArgs = emptyList(),
            )
            contentService.record(instance, ContentType.MOD, "sodium-0.5.0.jar", "Sodium", "AANobbMI", "0.5.0", "MODRINTH", Hashes.sha1(oldBytes))
            contentService.record(instance, ContentType.MOD, "lithium-0.14.0.jar", "Lithium", "gvQqBUqZ", "0.14.0", "MODRINTH", currentSha1)
            contentService.setEnabled(instance, ContentType.MOD, "lithium-0.14.0.jar", enabled = false)

            withServer(
                handler = { server ->
                    val port = server.address.port
                    server.createContext("/v2/version_files/update") { ex ->
                        val body = """
                            {
                              "$oldSha512": {
                                "id": "ver-new",
                                "project_id": "AANobbMI",
                                "version_number": "0.6.0",
                                "game_versions": ["1.21.4"],
                                "loaders": ["fabric"],
                                "version_type": "release",
                                "files": [{
                                  "url": "http://127.0.0.1:$port/dl/sodium-0.6.0.jar",
                                  "filename": "sodium-0.6.0.jar",
                                  "primary": true,
                                  "size": ${newBytes.size},
                                  "hashes": { "sha1": "$newSha1", "sha512": "$newSha512" }
                                }]
                              },
                              "$currentSha512": {
                                "id": "ver-same",
                                "project_id": "gvQqBUqZ",
                                "version_number": "0.14.0",
                                "game_versions": ["1.21.4"],
                                "loaders": ["fabric"],
                                "version_type": "release",
                                "files": [{
                                  "url": "http://127.0.0.1:$port/dl/lithium-0.14.0.jar",
                                  "filename": "lithium-0.14.0.jar",
                                  "primary": true,
                                  "size": ${currentBytes.size},
                                  "hashes": { "sha1": "$currentSha1", "sha512": "$currentSha512" }
                                }]
                              }
                            }
                        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/v2/version_files") { ex ->
                        val body = "{}".toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/v2/projects") { ex ->
                        val body = """
                            [{ "id": "AANobbMI", "slug": "sodium", "title": "Sodium", "project_type": "mod" }]
                        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/dl/sodium-0.6.0.jar") { ex ->
                        ex.sendResponseHeaders(200, newBytes.size.toLong())
                        ex.responseBody.use { it.write(newBytes) }
                    }
                },
            ) { baseUrl, client ->
                val modrinth = ModrinthRepository(client, modsDir, baseUrl = "$baseUrl/v2")
                val curseForge = CurseForgeRepository(client, apiKey = null, modsDir = modsDir)
                val downloader = Downloader(client)
                val modService = ModService(
                    ModCatalog(modrinth, curseForge),
                    downloader,
                    dir.resolve("cache"),
                    db,
                    contentService,
                    allowLoopbackHttpForTests = true,
                )
                val updateService = ModUpdateService(modrinth, curseForge, modService, contentService, downloader, db)

                val found = updateService.checkUpdates(instance)
                assertEquals(1, found.size)
                assertEquals("Sodium", found.single().title)
                assertEquals("0.6.0", found.single().targetVersion.versionNumber)

                val events = updateService.updateAll(instance, found).toList()
                val completed = events.filterIsInstance<ModBatchUpdateEvent.Completed>().single()
                assertEquals(1, completed.summary.updatedCount)
                assertTrue(completed.summary.failedFiles.isEmpty())
                val backupDir = completed.summary.backupDir
                assertNotNull(backupDir)
                assertTrue(Files.isRegularFile(backupDir!!.resolve("sodium-0.5.0.jar")))
                assertTrue(Files.isRegularFile(backupDir.resolve(ModUpdateService.MANIFEST_FILE_NAME)))
                assertFalse(Files.exists(oldFile))
                assertArrayEquals(newBytes, Files.readAllBytes(modsDir.resolve("sodium-0.6.0.jar")))

                val rollback = updateService.rollbackLatest(instance)
                assertEquals(1, rollback.restoredCount)
                assertArrayEquals(oldBytes, Files.readAllBytes(oldFile))
                assertFalse(Files.exists(modsDir.resolve("sodium-0.6.0.jar")))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `optimization preset picks loader fallback and skips unavailable mods`(@TempDir dir: Path) {
        val forgeJar = java.io.ByteArrayOutputStream().use { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("META-INF/mods.toml"))
                zip.write("modLoader=\"javafml\"\n".toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }
            out.toByteArray()
        }
        val forgeSha1 = Hashes.sha1(forgeJar)
        val db = Database.openInMemory()
        try {
            val contentService = InstalledContentService(db)
            val instance = Instance(
                id = 2L,
                name = "ForgePack",
                gameDir = dir,
                versionId = "1.20.1-forge-47.3.0",
                gameVersion = "1.20.1",
                loaderKind = LoaderKind.FORGE,
                loaderVersion = "47.3.0",
                memoryMb = 4096,
                jvmArgs = emptyList(),
            )
            Files.createDirectories(dir.resolve("mods"))

            withServer(
                handler = { server ->
                    val port = server.address.port
                    server.createContext("/v2/project/sodium") { ex ->
                        val body = """{ "id": "sodium", "slug": "sodium", "title": "Sodium", "project_type": "mod" }"""
                            .toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/v2/project/sodium/version") { ex ->
                        val body = "[]".toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/v2/project/embeddium") { ex ->
                        val body = """{ "id": "embeddium", "slug": "embeddium", "title": "Embeddium", "project_type": "mod" }"""
                            .toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/v2/project/embeddium/version") { ex ->
                        val body = """
                            [{
                              "id": "emb-1",
                              "project_id": "embeddium",
                              "version_number": "0.3.31",
                              "game_versions": ["1.20.1"],
                              "loaders": ["forge"],
                              "version_type": "release",
                              "files": [{
                                "url": "http://127.0.0.1:$port/dl/embeddium.jar",
                                "filename": "embeddium-0.3.31.jar",
                                "primary": true,
                                "size": ${forgeJar.size},
                                "hashes": { "sha1": "$forgeSha1" }
                              }],
                              "dependencies": []
                            }]
                        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }
                    server.createContext("/dl/embeddium.jar") { ex ->
                        ex.sendResponseHeaders(200, forgeJar.size.toLong())
                        ex.responseBody.use { it.write(forgeJar) }
                    }
                    server.createContext("/v2/project/") { ex ->
                        ex.sendResponseHeaders(404, -1)
                        ex.close()
                    }
                },
            ) { baseUrl, client ->
                val modrinth = ModrinthRepository(client, dir.resolve("mods"), baseUrl = "$baseUrl/v2")
                val curseForge = CurseForgeRepository(client, apiKey = null, modsDir = dir.resolve("mods"))
                val downloader = Downloader(client)
                val modService = ModService(
                    ModCatalog(modrinth, curseForge),
                    downloader,
                    dir.resolve("cache"),
                    db,
                    contentService,
                    allowLoopbackHttpForTests = true,
                )
                val presets = OptimizationPresetService(modrinth, modService, contentService)

                val events = presets.applyPreset(instance, OptimizationPreset.LOW_END_PC).toList()
                val completed = events.filterIsInstance<OptimizationPresetProgress.Completed>().single()
                assertEquals(listOf("Embeddium"), completed.summary.installed)
                assertTrue(completed.summary.skippedUnavailable.contains("FerriteCore"))
                assertTrue(Files.isRegularFile(dir.resolve("mods").resolve("embeddium-0.3.31.jar")))
            }
        } finally {
            db.close()
        }
    }
}
