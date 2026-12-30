package com.lumen.launcher.mods

import com.lumen.launcher.content.ContentArchive
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContent
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Database
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.LumenException
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModToggleAndDependencyTest {

    private fun testInstance(dir: Path, loader: LoaderKind? = LoaderKind.FABRIC) = Instance(
        id = 1L,
        name = "Stage1Test",
        gameDir = dir,
        versionId = if (loader != null) "1.21.4-${loader.apiToken}" else "1.21.4",
        gameVersion = "1.21.4",
        loaderKind = loader,
        loaderVersion = if (loader != null) "0.16.9" else null,
        memoryMb = 4096,
        jvmArgs = emptyList(),
    )

    private fun createJar(vararg entries: Pair<String, String>): ByteArray =
        ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zip ->
                for ((name, content) in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(StandardCharsets.UTF_8))
                    zip.closeEntry()
                }
            }
            out.toByteArray()
        }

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

    private fun version(
        projectId: String,
        number: String = "1.0.0",
        deps: List<ModDependency> = emptyList(),
        gameVersions: List<String> = listOf("1.21.4"),
        loaders: List<LoaderKind> = listOf(LoaderKind.FABRIC),
        source: ModSource = ModSource.MODRINTH,
    ) = ModVersion(
        id = "$projectId-$number",
        projectId = projectId,
        source = source,
        versionNumber = number,
        gameVersions = gameVersions,
        loaders = loaders,
        downloadUrl = "https://cdn.modrinth.com/data/$projectId/$number.jar",
        fileName = "$projectId-$number.jar",
        sha1 = null,
        fileSize = 100L,
        dependencies = deps,
        releaseChannel = "release",
    )

    private fun requiredDep(projectId: String, source: ModSource = ModSource.MODRINTH) =
        ModDependency(projectId = projectId, source = source, versionId = null, dependencyType = "required")

    @Test
    fun `mod toggle renames jar to disabled and back, stays in list, and blocks conflicts`(@TempDir dir: Path) =
        runBlocking {
            val db = Database.openInMemory()
            try {
                val modsDir = Files.createDirectories(dir.resolve("mods"))
                val jarPath = modsDir.resolve("sodium-0.6.0.jar")
                Files.writeString(jarPath, "jar-bytes")

                val contentService = InstalledContentService(db)
                val instance = testInstance(dir)
                contentService.record(instance, ContentType.MOD, "sodium-0.6.0.jar", "Sodium", "AANobbMI", "0.6.0", "MODRINTH")

                HttpClient(OkHttp).use { client ->
                    val modService = ModService(
                        ModCatalog(
                            modrinth = ModrinthRepository(client, modsDir),
                            curseForge = CurseForgeRepository(client, null, modsDir),
                        ),
                        Downloader(client),
                        dir.resolve("cache"),
                        db,
                        contentService,
                    )

                    val mod = modService.installedMods(instance).single()
                    assertTrue(mod.enabled)

                    // Disable -> sodium-0.6.0.jar.disabled
                    modService.setEnabled(instance, mod, enabled = false)
                    assertFalse(Files.exists(jarPath))
                    assertTrue(Files.isRegularFile(modsDir.resolve("sodium-0.6.0.jar.disabled")))

                    // Idempotent disable
                    modService.setEnabled(instance, mod, enabled = false)
                    assertTrue(Files.isRegularFile(modsDir.resolve("sodium-0.6.0.jar.disabled")))

                    // Disabled mod stays listed with enabled = false
                    val afterDisable = modService.installedMods(instance).single()
                    assertFalse(afterDisable.enabled)
                    assertEquals("sodium-0.6.0.jar", afterDisable.fileName)

                    // Re-enable -> sodium-0.6.0.jar
                    modService.setEnabled(instance, afterDisable, enabled = true)
                    assertTrue(Files.isRegularFile(jarPath))
                    assertFalse(Files.exists(modsDir.resolve("sodium-0.6.0.jar.disabled")))
                    assertTrue(modService.installedMods(instance).single().enabled)
                    assertTrue(contentService.load(instance, ContentType.MOD).single().enabled)

                    // Name conflict guard: both active and .disabled exist -> throws and leaves both intact
                    Files.writeString(modsDir.resolve("sodium-0.6.0.jar.disabled"), "other-bytes")
                    assertThrows(LumenException::class.java) {
                        ModFileName.toggle(modsDir, "sodium-0.6.0.jar", enabled = false)
                    }
                    assertThrows(LumenException::class.java) {
                        ModFileName.toggle(modsDir, "sodium-0.6.0.jar", enabled = true)
                    }
                    assertTrue(Files.isRegularFile(jarPath))
                    assertTrue(Files.isRegularFile(modsDir.resolve("sodium-0.6.0.jar.disabled")))
                    assertEquals("other-bytes", Files.readString(modsDir.resolve("sodium-0.6.0.jar.disabled")))

                    // SafePaths rejection on traversal and reserved names
                    listOf("../evil.jar", "..\\evil.jar", "sub/mod.jar", "CON.jar", "NUL.jar", "LPT1.jar").forEach { unsafe ->
                        assertThrows(LumenException::class.java) {
                            ModFileName.toggle(modsDir, unsafe, enabled = false)
                        }
                    }
                }
            } finally {
                db.close()
            }
        }

    @Test
    fun `dependency resolver terminates on cycles, enforces maxDepth, and skips installed ids`() {
        val k = { id: String -> ModKey(ModSource.MODRINTH, id) }

        // 3-node cycle A -> B -> C -> A
        val a = version("mod-a", deps = listOf(requiredDep("mod-b")))
        val b = version("mod-b", deps = listOf(requiredDep("mod-c")))
        val c = version("mod-c", deps = listOf(requiredDep("mod-a")))
        val cyclePlan = ModDependencyResolver.solve(
            roots = listOf(a),
            candidates = mapOf(k("mod-b") to listOf(b), k("mod-c") to listOf(c), k("mod-a") to listOf(a)),
            maxDepth = 3,
        )
        assertTrue(cyclePlan.ok)
        assertEquals(setOf("mod-a", "mod-b", "mod-c"), cyclePlan.versions.map { it.projectId }.toSet())

        // Depth limit: root(0) -> d1(1) -> d2(2) -> d3(3) -> d4(4 should NOT be pulled in at maxDepth = 3)
        val root = version("root", deps = listOf(requiredDep("d1")))
        val d1 = version("d1", deps = listOf(requiredDep("d2")))
        val d2 = version("d2", deps = listOf(requiredDep("d3")))
        val d3 = version("d3", deps = listOf(requiredDep("d4")))
        val d4 = version("d4")
        val depthPlan = ModDependencyResolver.solve(
            roots = listOf(root),
            candidates = mapOf(k("d1") to listOf(d1), k("d2") to listOf(d2), k("d3") to listOf(d3), k("d4") to listOf(d4)),
            maxDepth = 3,
        )
        assertTrue(depthPlan.ok)
        assertEquals(setOf("root", "d1", "d2", "d3"), depthPlan.versions.map { it.projectId }.toSet())

        // Already-installed dependency is skipped without requiring it in candidates
        val skipPlan = ModDependencyResolver.solve(
            roots = listOf(version("consumer", deps = listOf(requiredDep("fabric-api")))),
            candidates = emptyMap(),
            alreadyInstalledProjectIds = setOf("fabric-api"),
        )
        assertTrue(skipPlan.ok)
        assertEquals(listOf("consumer"), skipPlan.versions.map { it.projectId })
    }

    @Test
    fun `curseforge dependency relation types map according to CurseForge API spec`() {
        withServer(
            handler = { server ->
                server.createContext("/v1/mods/100/files") { ex ->
                    val body = """
                        {
                          "data": [{
                            "id": 999,
                            "displayName": "TestMod 1.0",
                            "fileName": "testmod-1.0.jar",
                            "downloadUrl": "https://mediafilez.forgecdn.net/files/999/testmod-1.0.jar",
                            "fileLength": 1234,
                            "gameVersions": ["1.21.4", "Fabric"],
                            "releaseType": 1,
                            "dependencies": [
                              { "modId": 1, "relationType": 1 },
                              { "modId": 2, "relationType": 2 },
                              { "modId": 3, "relationType": 3 },
                              { "modId": 5, "type": 5 },
                              { "modId": 6, "relationType": 6 }
                            ]
                          }]
                        }
                    """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            },
        ) { baseUrl, client ->
            val repo = CurseForgeRepository(client, apiKey = "dummy-key", baseUrl = "$baseUrl/v1")
            val versions = repo.versions("100", "1.21.4", LoaderKind.FABRIC)
            assertEquals(1, versions.size)
            val byId = versions.single().dependencies.associate { it.projectId to it.dependencyType }
            assertEquals("embedded", byId["1"])
            assertEquals("optional", byId["2"])
            assertEquals("required", byId["3"])
            assertEquals("incompatible", byId["5"])
            assertEquals("embedded", byId["6"])
        }
    }

    @Test
    fun `mod service install resolves transitive required deps and stops on cycles`(@TempDir dir: Path) {
        val mainJar = createJar("fabric.mod.json" to """{"id":"mainmod","depends":{"liba":"*"}}""")
        val libAJar = createJar("fabric.mod.json" to """{"id":"liba","depends":{"libb":"*"}}""")
        val libBJar = createJar("fabric.mod.json" to """{"id":"libb","depends":{"liba":"*"}}""")

        val db = Database.openInMemory()
        try {
            val contentService = InstalledContentService(db)
            val instance = testInstance(dir)
            Files.createDirectories(dir.resolve("mods"))

            withServer(
                handler = { server ->
                    val port = server.address.port
                    fun respond(ex: com.sun.net.httpserver.HttpExchange, text: String) {
                        val bytes = text.toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, bytes.size.toLong())
                        ex.responseBody.use { it.write(bytes) }
                    }
                    server.createContext("/v2/project/liba/version") { ex ->
                        respond(
                            ex,
                            """[{"id":"v-liba","project_id":"liba","version_number":"1.0","game_versions":["1.21.4"],"loaders":["fabric"],"version_type":"release","dependencies":[{"project_id":"libb","dependency_type":"required"}],"files":[{"url":"http://127.0.0.1:$port/dl/liba.jar","filename":"liba-1.0.jar","primary":true,"size":${libAJar.size},"hashes":{"sha1":"${Hashes.sha1(libAJar)}"}}]}]""",
                        )
                    }
                    server.createContext("/v2/project/liba") { ex ->
                        respond(ex, """{"id":"liba","slug":"liba","title":"Lib A","project_type":"mod"}""")
                    }
                    server.createContext("/v2/project/libb/version") { ex ->
                        respond(
                            ex,
                            """[{"id":"v-libb","project_id":"libb","version_number":"1.0","game_versions":["1.21.4"],"loaders":["fabric"],"version_type":"release","dependencies":[{"project_id":"liba","dependency_type":"required"}],"files":[{"url":"http://127.0.0.1:$port/dl/libb.jar","filename":"libb-1.0.jar","primary":true,"size":${libBJar.size},"hashes":{"sha1":"${Hashes.sha1(libBJar)}"}}]}]""",
                        )
                    }
                    server.createContext("/v2/project/libb") { ex ->
                        respond(ex, """{"id":"libb","slug":"libb","title":"Lib B","project_type":"mod"}""")
                    }
                    server.createContext("/dl/mainmod.jar") { ex ->
                        ex.sendResponseHeaders(200, mainJar.size.toLong())
                        ex.responseBody.use { it.write(mainJar) }
                    }
                    server.createContext("/dl/liba.jar") { ex ->
                        ex.sendResponseHeaders(200, libAJar.size.toLong())
                        ex.responseBody.use { it.write(libAJar) }
                    }
                    server.createContext("/dl/libb.jar") { ex ->
                        ex.sendResponseHeaders(200, libBJar.size.toLong())
                        ex.responseBody.use { it.write(libBJar) }
                    }
                },
            ) { baseUrl, client ->
                val modrinth = ModrinthRepository(client, dir.resolve("mods"), baseUrl = "$baseUrl/v2")
                val curseForge = CurseForgeRepository(client, null, dir.resolve("mods"))
                val modService = ModService(
                    ModCatalog(modrinth, curseForge),
                    Downloader(client),
                    dir.resolve("cache"),
                    db,
                    contentService,
                    allowLoopbackHttpForTests = true,
                )

                val rootVersion = ModVersion(
                    id = "v-main",
                    projectId = "mainmod",
                    source = ModSource.MODRINTH,
                    versionNumber = "1.0",
                    gameVersions = listOf("1.21.4"),
                    loaders = listOf(LoaderKind.FABRIC),
                    downloadUrl = "$baseUrl/dl/mainmod.jar",
                    fileName = "mainmod-1.0.jar",
                    sha1 = Hashes.sha1(mainJar),
                    fileSize = mainJar.size.toLong(),
                    dependencies = listOf(requiredDep("liba")),
                    releaseChannel = "release",
                    projectTitle = "MainMod",
                )
                val events = modService.install(rootVersion, instance, autoDependencies = true).toList()
                val done = events.filterIsInstance<ModProgress.Done>().single()
                assertEquals(setOf("mainmod", "liba", "libb"), done.installed.map { it.projectId }.toSet())
                assertTrue(Files.isRegularFile(dir.resolve("mods/mainmod-1.0.jar")))
                assertTrue(Files.isRegularFile(dir.resolve("mods/liba-1.0.jar")))
                assertTrue(Files.isRegularFile(dir.resolve("mods/libb-1.0.jar")))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `dependency audit detects missing Fabric API submodule and disabled required library`(@TempDir dir: Path) {
        val consumerJar = createJar(
            "fabric.mod.json" to """{"id":"coolmod","depends":{"fabric-lifecycle-events-v1":"*","cloth-config":"*"}}""",
        )
        val clothJar = createJar(
            "fabric.mod.json" to """{"id":"cloth-config"}""",
        )
        val fabricApiJar = createJar(
            "fabric.mod.json" to """{"id":"fabric-api"}""",
        )

        val modsDir = Files.createDirectories(dir.resolve("mods"))
        Files.write(modsDir.resolve("coolmod-1.0.jar"), consumerJar)
        Files.write(modsDir.resolve("cloth-config-15.0.jar.disabled"), clothJar)

        val db = Database.openInMemory()
        try {
            val contentService = InstalledContentService(db)
            val instance = testInstance(dir)

            withServer(
                handler = { server ->
                    val port = server.address.port
                    fun respond(ex: com.sun.net.httpserver.HttpExchange, text: String) {
                        val bytes = text.toByteArray(StandardCharsets.UTF_8)
                        ex.sendResponseHeaders(200, bytes.size.toLong())
                        ex.responseBody.use { it.write(bytes) }
                    }
                    server.createContext("/v2/version_files") { ex -> respond(ex, "{}") }
                    server.createContext("/v2/project/fabric-api/version") { ex ->
                        respond(
                            ex,
                            """[{"id":"fapi-1","project_id":"P7dR8mSH","version_number":"0.110.0+1.21.4","game_versions":["1.21.4"],"loaders":["fabric"],"version_type":"release","dependencies":[],"files":[{"url":"http://127.0.0.1:$port/dl/fabric-api.jar","filename":"fabric-api-0.110.0.jar","primary":true,"size":${fabricApiJar.size},"hashes":{"sha1":"${Hashes.sha1(fabricApiJar)}"}}]}]""",
                        )
                    }
                    server.createContext("/v2/project/fabric-api") { ex ->
                        respond(ex, """{"id":"P7dR8mSH","slug":"fabric-api","title":"Fabric API","project_type":"mod"}""")
                    }
                    server.createContext("/v2/project/P7dR8mSH/version") { ex ->
                        respond(
                            ex,
                            """[{"id":"fapi-1","project_id":"P7dR8mSH","version_number":"0.110.0+1.21.4","game_versions":["1.21.4"],"loaders":["fabric"],"version_type":"release","dependencies":[],"files":[{"url":"http://127.0.0.1:$port/dl/fabric-api.jar","filename":"fabric-api-0.110.0.jar","primary":true,"size":${fabricApiJar.size},"hashes":{"sha1":"${Hashes.sha1(fabricApiJar)}"}}]}]""",
                        )
                    }
                    server.createContext("/v2/project/cloth-config/version") { ex -> respond(ex, "[]") }
                    server.createContext("/v2/project/cloth-config") { ex ->
                        respond(ex, """{"id":"9s6osm5g","slug":"cloth-config","title":"Cloth Config API","project_type":"mod"}""")
                    }
                    server.createContext("/dl/fabric-api.jar") { ex ->
                        ex.sendResponseHeaders(200, fabricApiJar.size.toLong())
                        ex.responseBody.use { it.write(fabricApiJar) }
                    }
                },
            ) { baseUrl, client ->
                val modrinth = ModrinthRepository(client, modsDir, baseUrl = "$baseUrl/v2")
                val curseForge = CurseForgeRepository(client, null, modsDir)
                val modService = ModService(
                    ModCatalog(modrinth, curseForge),
                    Downloader(client),
                    dir.resolve("cache"),
                    db,
                    contentService,
                    allowLoopbackHttpForTests = true,
                )
                val auditService = ModDependencyAuditService(modrinth, curseForge, modService, contentService)

                val report = auditService.audit(instance)
                assertFalse(report.allSatisfied)
                val slugs = report.missing.map { it.slug }.toSet()
                assertTrue("fabric-api" in slugs, "Expected fabric-api in $slugs")
                assertTrue("cloth-config" in slugs, "Expected cloth-config in $slugs")
                assertEquals("cloth-config-15.0.jar", report.missing.first { it.slug == "cloth-config" }.disabledLocalFile)
                assertEquals(2, report.fixableCount)

                auditService.installMissing(instance, report).toList()
                assertTrue(Files.isRegularFile(modsDir.resolve("fabric-api-0.110.0.jar")))
                assertTrue(Files.isRegularFile(modsDir.resolve("cloth-config-15.0.jar")))
                assertFalse(Files.exists(modsDir.resolve("cloth-config-15.0.jar.disabled")))
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `shader loader advisor and shader or resourcepack path validation work correctly`(@TempDir dir: Path) {
        assertEquals("Iris", ShaderLoaderAdvisor.recommendedFor(LoaderKind.FABRIC)?.displayName)
        assertEquals("Iris", ShaderLoaderAdvisor.recommendedFor(LoaderKind.NEOFORGE)?.displayName)
        assertEquals("Iris", ShaderLoaderAdvisor.recommendedFor(LoaderKind.QUILT)?.displayName)
        assertEquals("Oculus", ShaderLoaderAdvisor.recommendedFor(LoaderKind.FORGE)?.displayName)
        assertNull(ShaderLoaderAdvisor.recommendedFor(null))

        val activeIris = InstalledContent(1L, ContentType.MOD, "YL57xq9U", "Iris Shaders", "1.8.0", "iris-1.8.0.jar", "MODRINTH", true, 0L)
        val disabledIris = activeIris.copy(enabled = false)
        val compatAddon = InstalledContent(1L, ContentType.MOD, "other", "Iris Flywheel Compat", "1.0", "iris-flywheel-compat.jar", "MODRINTH", true, 0L)

        assertTrue(ShaderLoaderAdvisor.hasShaderLoader(listOf(activeIris)))
        assertFalse(ShaderLoaderAdvisor.hasShaderLoader(listOf(disabledIris)))
        assertFalse(ShaderLoaderAdvisor.hasShaderLoader(listOf(compatAddon)))

        // Safe resolution & normalization for shaderpacks and resourcepacks
        val shaderTarget = ContentArchive.resolveInstallTarget(dir, ContentType.SHADER, "Complementary.jar")
        assertEquals(dir.toAbsolutePath().normalize().resolve("shaderpacks/Complementary.zip"), shaderTarget)

        val packTarget = ContentArchive.resolveInstallTarget(dir, ContentType.RESOURCEPACK, "Faithful.jar")
        assertEquals(dir.toAbsolutePath().normalize().resolve("resourcepacks/Faithful.zip"), packTarget)

        // Shader archive inspection accepts case-insensitive shaders/ and .glsl files.
        val shaderZip = dir.resolve("sample-shader.zip")
        Files.write(shaderZip, createJar("Shaders/composite.GLSL" to "void main() {}"))
        assertNull(ContentArchive.inspect(shaderZip, ContentType.SHADER))

        // Resourcepack archive inspection requires pack.mcmeta.
        val packZip = dir.resolve("sample-pack.zip")
        Files.write(packZip, createJar("pack.mcmeta" to """{"pack":{"pack_format":46,"description":"Test"}}"""))
        assertNull(ContentArchive.inspect(packZip, ContentType.RESOURCEPACK))

        for (type in listOf(ContentType.SHADER, ContentType.RESOURCEPACK)) {
            listOf("", "../evil.zip", "..\\evil.zip", "sub/pack.zip", "CON.zip", "NUL.zip", "LPT1.zip").forEach { unsafe ->
                assertThrows(LumenException::class.java) {
                    ContentArchive.resolveInstallTarget(dir, type, unsafe)
                }
            }
        }
    }

    @Test
    fun `mod service skips already manually installed library detected via local jar manifest`(@TempDir dir: Path) {
        val mainJar = createJar("fabric.mod.json" to """{"id":"mainmod","depends":{"fabric-api":"*"}}""")
        val manualFabricApi = createJar("fabric.mod.json" to """{"id":"fabric-api"}""")
        val modsDir = Files.createDirectories(dir.resolve("mods"))
        // Manually dropped jar with no DB record.
        Files.write(modsDir.resolve("fabric-api-manual.jar"), manualFabricApi)

        val db = Database.openInMemory()
        try {
            val contentService = InstalledContentService(db)
            val instance = testInstance(dir)

            withServer(
                handler = { server ->
                    server.createContext("/dl/mainmod.jar") { ex ->
                        ex.sendResponseHeaders(200, mainJar.size.toLong())
                        ex.responseBody.use { it.write(mainJar) }
                    }
                },
            ) { baseUrl, client ->
                val modrinth = ModrinthRepository(client, modsDir, baseUrl = "$baseUrl/v2")
                val curseForge = CurseForgeRepository(client, null, modsDir)
                val modService = ModService(
                    ModCatalog(modrinth, curseForge),
                    Downloader(client),
                    dir.resolve("cache"),
                    db,
                    contentService,
                    allowLoopbackHttpForTests = true,
                )
                val rootVersion = ModVersion(
                    id = "v-main",
                    projectId = "mainmod",
                    source = ModSource.MODRINTH,
                    versionNumber = "1.0",
                    gameVersions = listOf("1.21.4"),
                    loaders = listOf(LoaderKind.FABRIC),
                    downloadUrl = "$baseUrl/dl/mainmod.jar",
                    fileName = "mainmod-1.0.jar",
                    sha1 = Hashes.sha1(mainJar),
                    fileSize = mainJar.size.toLong(),
                    // Modrinth project ID for Fabric API (P7dR8mSH) — must be recognized from manual jar.
                    dependencies = listOf(requiredDep("P7dR8mSH")),
                    releaseChannel = "release",
                    projectTitle = "MainMod",
                )
                val events = modService.install(rootVersion, instance, autoDependencies = true).toList()
                val done = events.filterIsInstance<ModProgress.Done>().single()
                assertEquals(listOf("mainmod"), done.installed.map { it.projectId })
                assertTrue(Files.isRegularFile(modsDir.resolve("mainmod-1.0.jar")))
                assertTrue(Files.isRegularFile(modsDir.resolve("fabric-api-manual.jar")))
            }
        } finally {
            db.close()
        }
    }
}
