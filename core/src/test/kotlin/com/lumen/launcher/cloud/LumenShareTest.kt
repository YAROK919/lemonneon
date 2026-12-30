package com.lumen.launcher.cloud

import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.content.ContentType
import com.lumen.launcher.content.InstalledContentService
import com.lumen.launcher.db.Database
import com.lumen.launcher.db.Db
import com.lumen.launcher.db.InstalledContentRow
import com.lumen.launcher.db.Queries
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.Instance
import com.lumen.launcher.instances.InstanceDraft
import com.lumen.launcher.instances.InstanceService
import com.lumen.launcher.mods.CurseForgeRepository
import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.mods.ModCatalog
import com.lumen.launcher.mods.ModService
import com.lumen.launcher.mods.ModrinthRepository
import com.lumen.launcher.util.Hashes
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LumenShareTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var httpClient: HttpClient
    private lateinit var credentials: InMemoryCredentials
    private val capturedRequests = CopyOnWriteArrayList<Pair<String, String>>()

    @Volatile
    private var handler: (HttpExchange) -> Unit = { ex ->
        respond(ex, 404, """{"ok":false,"code":"not_found"}""")
    }

    @BeforeEach
    fun setUp() {
        capturedRequests.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            capturedRequests += "${ex.requestMethod} ${ex.requestURI.path}" to body
            handler(ex)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        credentials = InMemoryCredentials()
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, "lmn_secret_bearer_token")
        val json = CloudClient.defaultJson()
        httpClient = HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) { json(json) }
        }
    }

    @AfterEach
    fun tearDown() {
        httpClient.close()
        server.stop(0)
    }

    @Test
    fun `normalizes valid share codes and rejects malformed ones`() {
        assertEquals("LMN-9X2K", LumenShareService.normalizeShareCode("lmn-9x2k"))
        assertEquals("LMN-ABCD", LumenShareService.normalizeShareCode("  abcd  "))
        assertEquals("LMN-A1B2C3", LumenShareService.normalizeShareCode("LMN-a1b2c3"))
        assertNull(LumenShareService.normalizeShareCode("LMN-12"))
        assertNull(LumenShareService.normalizeShareCode("bad/code"))
        assertNull(LumenShareService.normalizeShareCode(""))
    }

    @Test
    fun `manifest serialization omits private paths worlds and secrets`(@TempDir tempDir: Path) = runTest {
        val db = createTestDb(tempDir.resolve("test.db"))
        try {
            val instanceDir = tempDir.resolve("instances").resolve("1-alice-pack")
            val modsDir = instanceDir.resolve("mods")
            val savesDir = instanceDir.resolve("saves").resolve("SecretWorld")
            Files.createDirectories(modsDir)
            Files.createDirectories(savesDir)
            Files.writeString(savesDir.resolve("level.dat"), "private-world-data")

            val jarBytes = makeModJar("sodium")
            val jarPath = modsDir.resolve("sodium-fabric-0.6.0.jar")
            Files.write(jarPath, jarBytes)
            val jarSha512 = Hashes.sha512(jarPath)

            // Unmatched local jar should be omitted from shared manifest.
            Files.write(modsDir.resolve("private-local-mod.jar"), makeModJar("localonly"))

            val installed = InstalledContentService(db)
            val instances = InstanceService(db)
            val instance = Instance(
                id = 1L,
                name = "Cozy Pack C:\\Users\\Alice\\secret cf_secret_key_777",
                gameDir = instanceDir,
                versionId = "fabric-loader-0.16.9-1.21.4",
                gameVersion = "1.21.4",
                loaderKind = LoaderKind.FABRIC,
                loaderVersion = "0.16.9",
                memoryMb = 4096,
                jvmArgs = emptyList(),
                javaPath = null,
                accountUuid = null,
                offlineNickname = "Alice",
            )

            // Mock Modrinth SHA-512 lookup + project lookup + Cloud share endpoint.
            handler = { ex ->
                when (ex.requestURI.path) {
                    "/v2/version_files" -> respond(
                        ex,
                        200,
                        """{"$jarSha512":{"id":"ver_sod_1","project_id":"AANobbMI","name":"Sodium 0.6.0","version_number":"0.6.0","game_versions":["1.21.4"],"loaders":["fabric"],"files":[{"filename":"sodium-fabric-0.6.0.jar","url":"$baseUrl/dl/sodium.jar","primary":true,"hashes":{"sha512":"$jarSha512"}}]}}""",
                    )
                    "/v2/projects" -> respond(
                        ex,
                        200,
                        """[{"id":"AANobbMI","slug":"sodium","title":"Sodium","description":"Fast","project_type":"mod"}]""",
                    )
                    "/api/packs/share" -> respond(
                        ex,
                        201,
                        """{"ok":true,"code":"LMN-7Q4Z","pack":{"code":"LMN-7Q4Z","title":"Alice Pack","mcVersion":"1.21.4","loader":"fabric","downloads":0,"manifest":{"formatVersion":1,"title":"Alice Pack","mcVersion":"1.21.4","loader":"fabric","loaderVersion":"0.16.9","mods":[{"source":"modrinth","projectId":"AANobbMI","name":"Sodium","versionId":"ver_sod_1","versionNumber":"0.6.0","fileName":"sodium-fabric-0.6.0.jar"}]}}}""",
                    )
                    else -> respond(ex, 404, "{}")
                }
            }

            val modrinth = ModrinthRepository(httpClient, tempDir.resolve("cache"), baseUrl = "$baseUrl/v2")
            val curseForge = CurseForgeRepository(httpClient, null, tempDir.resolve("cf-cache"))
            val downloader = Downloader(httpClient)
            val modService = ModService(ModCatalog(modrinth, curseForge), downloader, tempDir.resolve("mc"), db, installed)
            val cloud = CloudClient(
                client = httpClient,
                credentials = credentials,
                baseUrlProvider = { baseUrl },
                extraSecretsProvider = { listOf("cf_secret_key_777") },
            )
            val shareService = LumenShareService(cloud, instances, modService, modrinth, curseForge, installed, db = db)

            val built = shareService.buildManifest(instance, extraSecrets = listOf("cf_secret_key_777"))
            assertEquals(1, built.manifest.mods.size)
            assertEquals(listOf("private-local-mod.jar"), built.omittedLocalMods)

            val serialized = Json.encodeToString(CloudShareManifest.serializer(), built.manifest)
            assertFalse(serialized.contains("Alice"), "Username leaked: $serialized")
            assertFalse(serialized.contains("C:\\"), "Windows path leaked: $serialized")
            assertFalse(serialized.contains("SecretWorld"), "World leaked: $serialized")
            assertFalse(serialized.contains("cf_secret_key_777"), "API key leaked: $serialized")
            assertFalse(serialized.contains("lmn_secret_bearer_token"), "Session token leaked: $serialized")
            assertEquals("sodium-fabric-0.6.0.jar", built.manifest.mods.first().fileName)

            val uploaded = shareService.shareInstance(instance, extraSecrets = listOf("cf_secret_key_777"))
            assertEquals("LMN-7Q4Z", uploaded.shared.code)
        } finally {
            db.close()
        }
    }

    @Test
    fun `fetchSharedModpack works publicly without bearer token`() = runTest {
        val anonCreds = InMemoryCredentials()
        val cloud = CloudClient(httpClient, anonCreds, baseUrlProvider = { baseUrl })
        handler = { ex ->
            assertEquals("GET", ex.requestMethod)
            assertEquals("/api/packs/LMN-5K9M", ex.requestURI.path)
            assertNull(ex.requestHeaders.getFirst("Authorization"))
            respond(
                ex,
                200,
                """{"ok":true,"pack":{"code":"LMN-5K9M","title":"Friends Pack","mcVersion":"1.21.4","loader":"fabric","downloads":3,"manifest":{"formatVersion":1,"title":"Friends Pack","mcVersion":"1.21.4","loader":"fabric","loaderVersion":"0.16.9","mods":[]}}}""",
            )
        }

        val pack = cloud.fetchSharedModpack("5k9m")
        assertEquals("LMN-5K9M", pack.code)
        assertEquals("Friends Pack", pack.title)
        assertEquals(3, pack.downloads)
    }

    @Test
    fun `updatable share persists metadata on owner and syncs subscriber with dot-backup-mods backup`(@TempDir tempDir: Path) = runTest {
        val db = Database.open(tempDir.resolve("share-sync.db"))
        val instancesRoot = tempDir.resolve("instances")
        try {
            val instances = InstanceService(db, instancesRoot = instancesRoot)
            val installed = InstalledContentService(db)
            val modrinth = ModrinthRepository(httpClient, tempDir.resolve("cache"), baseUrl = "$baseUrl/v2")
            val curseForge = CurseForgeRepository(httpClient, null, tempDir.resolve("cf-cache"))
            val downloader = Downloader(httpClient)
            val modService = ModService(
                ModCatalog(modrinth, curseForge),
                downloader,
                tempDir.resolve("mc"),
                db,
                installed,
                allowLoopbackHttpForTests = true,
            )
            val cloud = CloudClient(httpClient, credentials, baseUrlProvider = { baseUrl })
            val shareService = LumenShareService(
                cloudClient = cloud,
                instanceService = instances,
                modService = modService,
                modrinth = modrinth,
                curseForge = curseForge,
                installedContent = installed,
                db = db,
                allowLoopbackHttpForTests = true,
            )

            // 1. Owner shares an instance and updates it via PUT /api/packs/:code.
            val authorInst = instances.create(
                InstanceDraft(
                    name = "Author Pack",
                    versionId = "fabric-loader-0.16.9-1.21.4",
                    loaderKind = LoaderKind.FABRIC,
                    loaderVersion = "0.16.9",
                ),
            ).let { it.copy(gameVersion = "1.21.4").also { u -> instances.update(u) } }
            val sodiumBytes = makeModJar("sodium")
            val lithiumBytes = makeModJar("lithium")
            Files.write(authorInst.gameDir.resolve("mods").resolve("sodium-0.6.0.jar"), sodiumBytes)
            Queries.upsertInstalledContent(
                db,
                InstalledContentRow(
                    instanceId = authorInst.id,
                    contentType = ContentType.MOD.token,
                    projectId = "AANobbMI",
                    title = "Sodium",
                    versionNumber = "0.6.0",
                    fileName = "sodium-0.6.0.jar",
                    source = "modrinth",
                    enabled = true,
                    installedAt = 1L,
                ),
            )

            handler = { ex ->
                when {
                    ex.requestMethod == "POST" && ex.requestURI.path == "/api/packs/share" -> respond(
                        ex,
                        201,
                        """{"ok":true,"code":"LMN-UP01","pack":{"code":"LMN-UP01","title":"Author Pack","mcVersion":"1.21.4","loader":"fabric","downloads":0,"version":1,"updatedAt":null,"manifest":{"formatVersion":1,"title":"Author Pack","mcVersion":"1.21.4","loader":"fabric","loaderVersion":"0.16.9","mods":[{"source":"modrinth","projectId":"AANobbMI","name":"Sodium","versionNumber":"0.6.0","fileName":"sodium-0.6.0.jar"}]}}}""",
                    )
                    ex.requestMethod == "PUT" && ex.requestURI.path == "/api/packs/LMN-UP01" -> respond(
                        ex,
                        200,
                        """{"ok":true,"code":"LMN-UP01","pack":{"code":"LMN-UP01","title":"Author Pack","mcVersion":"1.21.4","loader":"fabric","downloads":0,"version":2,"updatedAt":"2026-12-30T12:20:00Z","manifest":{"formatVersion":1,"title":"Author Pack","mcVersion":"1.21.4","loader":"fabric","loaderVersion":"0.16.9","mods":[{"source":"modrinth","projectId":"gvQqBUqZ","name":"Lithium","versionNumber":"0.14.0","fileName":"lithium-0.14.0.jar"}]}}}""",
                    )
                    ex.requestMethod == "GET" && ex.requestURI.path == "/api/packs/LMN-UP01" -> respond(
                        ex,
                        200,
                        """{"ok":true,"code":"LMN-UP01","pack":{"code":"LMN-UP01","title":"Author Pack","mcVersion":"1.21.4","loader":"fabric","downloads":2,"version":2,"updatedAt":"2026-12-30T12:20:00Z","manifest":{"formatVersion":1,"title":"Author Pack","mcVersion":"1.21.4","loader":"fabric","loaderVersion":"0.16.9","mods":[{"source":"modrinth","projectId":"gvQqBUqZ","name":"Lithium","versionNumber":"0.14.0","fileName":"lithium-0.14.0.jar"}]}}}""",
                    )
                    ex.requestURI.path == "/v2/project/gvQqBUqZ" -> respond(
                        ex,
                        200,
                        """{"id":"gvQqBUqZ","slug":"lithium","title":"Lithium","description":"Optimization","project_type":"mod"}""",
                    )
                    ex.requestURI.path == "/v2/project/gvQqBUqZ/version" -> respond(
                        ex,
                        200,
                        """[{"id":"ver_lit_1","project_id":"gvQqBUqZ","name":"Lithium 0.14.0","version_number":"0.14.0","game_versions":["1.21.4"],"loaders":["fabric"],"files":[{"filename":"lithium-0.14.0.jar","url":"$baseUrl/dl/lithium-0.14.0.jar","primary":true}]}]""",
                    )
                    ex.requestURI.path == "/dl/lithium-0.14.0.jar" -> {
                        ex.responseHeaders.add("Content-Type", "application/java-archive")
                        ex.sendResponseHeaders(200, lithiumBytes.size.toLong())
                        ex.responseBody.use { it.write(lithiumBytes) }
                    }
                    else -> respond(ex, 404, """{"ok":false,"code":"not_found"}""")
                }
            }

            val sharedRes = shareService.shareInstance(authorInst)
            assertEquals("LMN-UP01", sharedRes.shared.code)
            val savedAuthor = instances.list().first { it.id == authorInst.id }
            assertEquals("LMN-UP01", savedAuthor.shareCode)
            assertEquals(1, savedAuthor.shareVersion)
            assertTrue(savedAuthor.isShareOwner)

            val updatedRes = shareService.updateSharedInstance(savedAuthor)
            assertEquals(2, updatedRes.shared.version)
            val updatedAuthor = instances.list().first { it.id == authorInst.id }
            assertEquals(2, updatedAuthor.shareVersion)
            assertTrue(updatedAuthor.isShareOwner)

            // 2. Subscriber instance imported at v1 detects diff (added Lithium, removed Sodium) and syncs with .backup-mods/.
            val subInst = instances.create(
                InstanceDraft(
                    name = "Subscriber Pack",
                    versionId = "fabric-loader-0.16.9-1.21.4",
                    loaderKind = LoaderKind.FABRIC,
                    loaderVersion = "0.16.9",
                ),
            ).let { it.copy(gameVersion = "1.21.4").also { u -> instances.update(u) } }
                .let { instances.updateShareMetadata(it.id, "LMN-UP01", 1, isShareOwner = false) }

            Files.write(subInst.gameDir.resolve("mods").resolve("sodium-0.6.0.jar"), sodiumBytes)
            Queries.upsertInstalledContent(
                db,
                InstalledContentRow(
                    instanceId = subInst.id,
                    contentType = ContentType.MOD.token,
                    projectId = "AANobbMI",
                    title = "Sodium",
                    versionNumber = "0.6.0",
                    fileName = "sodium-0.6.0.jar",
                    source = "modrinth",
                    enabled = true,
                    installedAt = 1L,
                ),
            )

            val diff = shareService.checkShareUpdate(subInst)
            assertTrue(diff.hasChanges)
            assertEquals(1, diff.localVersion)
            assertEquals(2, diff.remoteVersion)
            assertEquals(listOf("Lithium"), diff.addedMods.map { it.name })
            assertEquals(listOf("Sodium"), diff.removedMods.map { it.title })

            val events = shareService.syncSharedInstance(subInst, diff).toList()
            val completed = events.filterIsInstance<ShareSyncEvent.Completed>().single().summary
            assertEquals(2, completed.newVersion)
            assertEquals(1, completed.backedUpCount)
            assertEquals(listOf("Lithium"), completed.addedMods)
            assertEquals(listOf("Sodium"), completed.removedMods)

            // Verify backup exists in .backup-mods/ and contains the previous sodium jar.
            assertTrue(completed.backupDir.parent.fileName.toString() == LumenShareService.SHARE_BACKUP_DIR_NAME)
            assertTrue(Files.isRegularFile(completed.backupDir.resolve("sodium-0.6.0.jar")))

            // Verify mods/ has Lithium installed and Sodium removed.
            assertFalse(Files.exists(subInst.gameDir.resolve("mods").resolve("sodium-0.6.0.jar")))
            assertTrue(Files.isRegularFile(subInst.gameDir.resolve("mods").resolve("lithium-0.14.0.jar")))

            // Verify DB metadata updated to v2 and stays subscriber (isShareOwner = false).
            val syncedSub = instances.list().first { it.id == subInst.id }
            assertEquals(2, syncedSub.shareVersion)
            assertFalse(syncedSub.isShareOwner)

            // Verify manifest validation rejects path traversal filenames in remote packs.
            val badPack = CloudSharedModpack(
                code = "LMN-BAD1",
                title = "Bad",
                mcVersion = "1.21.4",
                loader = "fabric",
                version = 2,
                manifest = CloudShareManifest(
                    title = "Bad",
                    mcVersion = "1.21.4",
                    loader = "fabric",
                    mods = listOf(
                        CloudShareModEntry(
                            source = "modrinth",
                            projectId = "AANobbMI",
                            name = "Evil",
                            fileName = "../evil.jar",
                        ),
                    ),
                ),
            )
            var rejected = false
            try {
                LumenShareService.validateRemotePack(badPack)
            } catch (e: CloudException) {
                rejected = e.kind == CloudErrorKind.VALIDATION
            }
            assertTrue(rejected, "Expected validateRemotePack to reject traversal fileName")
        } finally {
            db.close()
        }
    }

    private fun makeModJar(id: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("fabric.mod.json"))
            zip.write("""{"schemaVersion":1,"id":"$id","version":"1.0.0"}""".toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun createTestDb(file: Path): Db {
        val conn = DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}")
        val db = Db(conn)
        // Trigger schema setup cleanly by calling standard table DDL via Database initializer if needed.
        conn.createStatement().use { stmt ->
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS instances (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE,
                    game_dir TEXT NOT NULL,
                    version_id TEXT NOT NULL,
                    game_version TEXT,
                    loader_id TEXT,
                    loader_kind TEXT,
                    loader_version TEXT,
                    memory_mb INTEGER NOT NULL,
                    jvm_args TEXT NOT NULL DEFAULT '',
                    window_width INTEGER,
                    window_height INTEGER,
                    java_path TEXT,
                    icon_path TEXT,
                    account_uuid TEXT,
                    offline_nickname TEXT,
                    last_played_at INTEGER,
                    previous_game_version TEXT,
                    previous_loader_kind TEXT,
                    previous_loader_version TEXT
                )
                """.trimIndent(),
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS instance_mods (
                    instance_id INTEGER NOT NULL,
                    mod_id TEXT NOT NULL,
                    mod_name TEXT NOT NULL,
                    project_id TEXT,
                    source TEXT,
                    installed_version TEXT,
                    enabled INTEGER NOT NULL DEFAULT 1,
                    PRIMARY KEY(instance_id, mod_id)
                )
                """.trimIndent(),
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS installed_content (
                    instance_id INTEGER NOT NULL,
                    content_type TEXT NOT NULL,
                    project_id TEXT,
                    title TEXT NOT NULL,
                    version_number TEXT,
                    file_name TEXT NOT NULL,
                    source TEXT,
                    enabled INTEGER NOT NULL DEFAULT 1,
                    installed_at INTEGER NOT NULL,
                    sha1 TEXT,
                    world_name TEXT,
                    PRIMARY KEY(instance_id, content_type, file_name)
                )
                """.trimIndent(),
            )
        }
        return db
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private class InMemoryCredentials : CredentialStore {
        private val map = HashMap<String, String>()
        override fun save(key: String, value: String) { map[key] = value }
        override fun load(key: String): String? = map[key]
        override fun delete(key: String) { map.remove(key) }
    }
}
