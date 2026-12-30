package com.lumen.launcher.cloud

import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.launch.SupportBundleExporter
import com.lumen.launcher.updater.ReleaseConfig
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

class CloudClientTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var credentials: InMemoryCredentialStore
    private lateinit var httpClient: HttpClient
    private val capturedBodies = CopyOnWriteArrayList<Pair<String, String>>()
    private val capturedAuth = CopyOnWriteArrayList<String?>()

    @Volatile
    private var handler: (HttpExchange) -> Unit = { exchange ->
        respond(exchange, 404, """{"ok":false,"code":"not_found"}""")
    }

    @BeforeEach
    fun setUp() {
        capturedBodies.clear()
        capturedAuth.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val reqBody = exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            capturedBodies += "${exchange.requestMethod} ${exchange.requestURI}" to reqBody
            capturedAuth += exchange.requestHeaders.getFirst("Authorization")
            handler(exchange)
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        credentials = InMemoryCredentialStore()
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
    fun `release config normalizes and resolves cloud URL overrides`() {
        assertEquals(
            "https://lumen-cloud.lumenstudio-by.workers.dev",
            ReleaseConfig.normalizeCloudUrl("[https://lumen-cloud.<lumenstudio-by>.workers.dev]/api/"),
        )
        assertEquals(
            "http://127.0.0.1:8787",
            ReleaseConfig.normalizeCloudUrl("http://127.0.0.1:8787/"),
        )
        assertEquals("", ReleaseConfig.normalizeCloudUrl("http://example.com"))
        assertEquals(
            "",
            ReleaseConfig.cloudUrl(storedOverride = "none", property = "https://a.example", env = "https://b.example"),
        )
        assertEquals(
            "https://prop.example",
            ReleaseConfig.cloudUrl(storedOverride = null, property = "https://prop.example", env = "https://env.example"),
        )
        assertEquals(
            "https://env.example",
            ReleaseConfig.cloudUrl(storedOverride = "", property = "", env = "https://env.example"),
        )
    }

    @Test
    fun `register login getMe and logout persist and clear session token in credential store`() = runTest {
        val cloud = CloudClient(httpClient, credentials, baseUrlProvider = { baseUrl })
        handler = { exchange ->
            when (exchange.requestURI.path) {
                "/api/auth/register" -> respond(
                    exchange,
                    201,
                    """{"ok":true,"token":"lmn_tok_1","expiresAt":9999999999,"user":{"id":7,"username":"Alice","role":"user"}}""",
                )
                "/api/auth/me" -> respond(
                    exchange,
                    200,
                    """{"ok":true,"user":{"id":7,"username":"Alice","role":"helper","createdAt":1000}}""",
                )
                "/api/auth/logout" -> respond(exchange, 200, """{"ok":true}""")
                else -> respond(exchange, 404, """{"ok":false,"code":"not_found"}""")
            }
        }

        val registered = cloud.register("Alice", "super-secret-password")
        assertEquals(CloudRole.USER, registered.role)
        assertEquals("lmn_tok_1", credentials.load(CLOUD_SESSION_CREDENTIAL_KEY))

        val me = cloud.getMe()
        assertEquals(CloudRole.HELPER, me.role)
        assertTrue(me.role.isStaff)
        assertEquals("Bearer lmn_tok_1", capturedAuth.last())

        cloud.logout()
        assertNull(credentials.load(CLOUD_SESSION_CREDENTIAL_KEY))
    }

    @Test
    fun `handles 401 403 429 503 not configured and offline errors cleanly`() = runTest {
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, "lmn_stale")
        val cloud = CloudClient(httpClient, credentials, baseUrlProvider = { baseUrl })

        // 401 clears stored token
        handler = { ex -> respond(ex, 401, """{"ok":false,"code":"session_expired","error":{"code":"session_expired","message":"expired"}}""") }
        val err401 = assertCloudThrows { cloud.getMe() }
        assertEquals(CloudErrorKind.UNAUTHORIZED, err401.kind)
        assertEquals("session_expired", err401.serverCode)
        assertNull(credentials.load(CLOUD_SESSION_CREDENTIAL_KEY))

        // Re-seed token for subsequent checks
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, "lmn_live")

        // 403 forbidden
        handler = { ex -> respond(ex, 403, """{"ok":false,"code":"forbidden"}""") }
        assertEquals(CloudErrorKind.FORBIDDEN, assertCloudThrows { cloud.staffTickets() }.kind)

        // 429 daily AI limit
        handler = { ex ->
            respond(
                ex,
                429,
                """{"ok":false,"code":"ai_daily_limit_exceeded","remainingToday":0}""",
            )
        }
        val err429 = assertCloudThrows {
            cloud.aiChat(listOf(CloudAiMessage("user", "hi")))
        }
        assertEquals(CloudErrorKind.RATE_LIMITED, err429.kind)
        assertEquals(0, err429.remainingToday)

        // 503 AI not configured
        handler = { ex -> respond(ex, 503, """{"ok":false,"code":"ai_not_configured"}""") }
        assertEquals(
            CloudErrorKind.AI_NOT_CONFIGURED,
            assertCloudThrows { cloud.aiChat(listOf(CloudAiMessage("user", "hi"))) }.kind,
        )

        // Empty base URL -> NOT_CONFIGURED
        val unconfigured = CloudClient(httpClient, credentials, baseUrlProvider = { "" })
        assertFalse(unconfigured.isConfigured())
        assertFalse(unconfigured.health())
        assertEquals(CloudErrorKind.NOT_CONFIGURED, assertCloudThrows { unconfigured.myTickets() }.kind)

        // Stopped port -> OFFLINE
        server.stop(0)
        assertEquals(CloudErrorKind.OFFLINE, assertCloudThrows { cloud.myTickets() }.kind)
    }

    @Test
    fun `redacts tokens paths and extra secrets before sending tickets and AI prompts`() = runTest {
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, "lmn_session_secret_value")
        val cfSecret = "cf_secret_key_xyz_999"
        val cloud = CloudClient(
            client = httpClient,
            credentials = credentials,
            baseUrlProvider = { baseUrl },
            extraSecretsProvider = { listOf(cfSecret) },
        )

        handler = { ex ->
            when (ex.requestURI.path) {
                "/api/tickets" -> respond(
                    ex,
                    201,
                    """{"ok":true,"ticket":{"id":42,"userId":7,"subject":"Crash","status":"open","createdAt":1,"updatedAt":2},"messages":[],"attachments":[]}""",
                )
                "/api/ai/chat" -> respond(
                    ex,
                    200,
                    """{"ok":true,"reply":"Update Sodium.","remainingToday":19}""",
                )
                else -> respond(ex, 404, """{"ok":false,"code":"not_found"}""")
            }
        }

        cloud.createTicket(
            subject = "Crash with $cfSecret",
            message = "Args: --accessToken tok_abc123456 at C:\\Users\\Alice\\AppData\\Roaming\\Lumen",
            attachmentFilename = "support.txt",
            attachmentContent = "Token lmn_session_secret_value and key $cfSecret in C:\\Users\\Alice\\crash.txt",
        )
        val ticketBody = capturedBodies.last().second
        assertFalse(ticketBody.contains("tok_abc123456"), "accessToken leaked: $ticketBody")
        assertFalse(ticketBody.contains(cfSecret), "CurseForge key leaked: $ticketBody")
        assertFalse(ticketBody.contains("lmn_session_secret_value"), "Session token leaked: $ticketBody")
        assertFalse(ticketBody.contains("Alice"), "Username leaked: $ticketBody")

        val reply = cloud.aiChat(
            messages = listOf(CloudAiMessage("user", "Help with C:\\Users\\Alice\\mods")),
            context = CloudAiContext(
                mcVersion = "1.21.4",
                loader = "Fabric",
                mods = listOf("Sodium"),
                crashSnippet = "launch --accessToken super_token_987 key=$cfSecret",
            ),
        )
        assertEquals("Update Sodium.", reply.reply)
        assertEquals(19, reply.remainingToday)

        val aiBody = capturedBodies.last().second
        val parsedAi = Json.parseToJsonElement(aiBody).jsonObject
        val sentSnippet = parsedAi["context"]!!.jsonObject["crashSnippet"]!!.jsonPrimitive.content
        val sentUserMsg = parsedAi["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
        assertFalse(sentSnippet.contains("super_token_987"))
        assertFalse(sentSnippet.contains(cfSecret))
        assertFalse(sentUserMsg.contains("Alice"))
    }

    @Test
    fun `support bundle text report and crash snippet stay redacted and bounded`(@TempDir tempDir: Path) {
        val logsDir = tempDir.resolve("logs")
        val crashDir = tempDir.resolve("crash-reports")
        Files.createDirectories(logsDir)
        Files.createDirectories(crashDir)
        Files.writeString(
            crashDir.resolve("crash-2026.txt"),
            "Crash at C:\\Users\\Bob\\instance --accessToken my_secret_token_999\n" + "line\n".repeat(4000),
        )
        val input = SupportBundleExporter.BundleInput(
            logsDir = logsDir,
            runtimeDir = tempDir.resolve("runtime"),
            crashReportsDir = crashDir,
            extraSecrets = listOf("extra_secret_42"),
        )
        val report = SupportBundleExporter.buildRedactedTextReport(input, maxBytes = 4096)
        assertTrue(report.toByteArray(StandardCharsets.UTF_8).size <= 4096)
        assertFalse(report.contains("my_secret_token_999"))
        assertFalse(report.contains("Bob"))

        val snippet = SupportBundleExporter.readLatestRedactedCrashSnippet(input, maxChars = 2200)
        assertNotNull(snippet)
        assertTrue(snippet!!.length <= 2200)
        assertFalse(snippet.contains("my_secret_token_999"))
        assertFalse(snippet.contains("Bob"))
    }

    @Test
    fun `announcements endpoints support public fetch, client-side https validation, publish, and delete`() = runTest {
        val cloud = CloudClient(httpClient, credentials, baseUrlProvider = { baseUrl })
        handler = { ex ->
            when {
                ex.requestMethod == "GET" && ex.requestURI.path == "/api/announcements/active" -> {
                    assertNull(ex.requestHeaders.getFirst("Authorization"))
                    respond(
                        ex,
                        200,
                        """{"ok":true,"announcement":{"id":"ann-1","title":"Update 1.0.8","body":"Live now","ctaLabel":"Notes","ctaUrl":"https://github.com/LumenStudio/Lumen","createdAt":"2026-12-30T12:00:00Z"}}""",
                    )
                }
                ex.requestMethod == "POST" && ex.requestURI.path == "/api/admin/announcements" -> respond(
                    ex,
                    201,
                    """{"ok":true,"announcement":{"id":"ann-2","title":"Notice","body":"Maintenance","ctaLabel":"Status","ctaUrl":"https://status.example.com","createdAt":"2026-12-30T12:05:00Z"}}""",
                )
                ex.requestMethod == "DELETE" && ex.requestURI.path == "/api/admin/announcements/ann-2" -> respond(
                    ex,
                    200,
                    """{"ok":true,"id":"ann-2"}""",
                )
                else -> respond(ex, 404, """{"ok":false,"code":"not_found"}""")
            }
        }

        // Public fetch requires no bearer token.
        val active = cloud.getActiveAnnouncement()
        assertNotNull(active)
        assertEquals("ann-1", active!!.id)
        assertEquals("https://github.com/LumenStudio/Lumen", active.ctaUrl)

        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, "lmn_owner_tok")

        // Reject unsafe CTA URLs client-side before sending any request.
        for (badUrl in listOf("javascript:alert(1)", "http://example.com", "https://127.0.0.1/x", "file:///C:/a")) {
            val err = assertCloudThrows {
                cloud.publishAnnouncement("Notice", "Body", "Open", badUrl)
            }
            assertEquals(CloudErrorKind.VALIDATION, err.kind)
            assertEquals("invalid_cta_url", err.serverCode)
        }

        val created = cloud.publishAnnouncement("Notice", "Maintenance", "Status", "https://status.example.com")
        assertEquals("ann-2", created.id)
        assertEquals("Bearer lmn_owner_tok", capturedAuth.last())

        cloud.deleteAnnouncement("ann-2")
        assertEquals("DELETE /api/admin/announcements/ann-2", capturedBodies.last().first)
    }

    @Test
    fun `updateSharedModpack sends PUT with bearer token and parses version and updatedAt`() = runTest {
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, "lmn_author_tok")
        val cloud = CloudClient(httpClient, credentials, baseUrlProvider = { baseUrl })
        handler = { ex ->
            assertEquals("PUT", ex.requestMethod)
            assertEquals("/api/packs/LMN-9X2K", ex.requestURI.path)
            assertEquals("Bearer lmn_author_tok", ex.requestHeaders.getFirst("Authorization"))
            respond(
                ex,
                200,
                """{"ok":true,"code":"LMN-9X2K","pack":{"code":"LMN-9X2K","title":"Cozy Pack","mcVersion":"1.21.4","loader":"fabric","downloads":4,"version":2,"updatedAt":"2026-12-30T12:10:00Z","manifest":{"formatVersion":1,"title":"Cozy Pack","mcVersion":"1.21.4","loader":"fabric","mods":[]}}}""",
            )
        }

        val updated = cloud.updateSharedModpack(
            "lmn-9x2k",
            CloudShareManifest(title = "Cozy Pack", mcVersion = "1.21.4", loader = "fabric", mods = emptyList()),
        )
        assertEquals("LMN-9X2K", updated.code)
        assertEquals(2, updated.version)
        assertEquals("2026-12-30T12:10:00Z", updated.updatedAt)
    }

    private suspend fun assertCloudThrows(block: suspend () -> Unit): CloudException {
        try {
            block()
        } catch (e: CloudException) {
            return e
        }
        throw AssertionError("Expected CloudException to be thrown")
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private class InMemoryCredentialStore : CredentialStore {
        private val map = HashMap<String, String>()
        override fun save(key: String, value: String) {
            map[key] = value
        }
        override fun load(key: String): String? = map[key]
        override fun delete(key: String) {
            map.remove(key)
        }
    }
}
