package com.lumen.launcher.cloud

import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.launch.SupportBundleExporter
import com.lumen.launcher.updater.ReleaseConfig
import com.lumen.launcher.util.Sanitizers
import com.lumen.launcher.util.SensitiveDataRedactor
import com.lumen.launcher.util.UrlSafety
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.retry
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.channels.UnresolvedAddressException
import kotlin.coroutines.cancellation.CancellationException

/** DPAPI credential-store key holding the Lumen Cloud session bearer token. */
const val CLOUD_SESSION_CREDENTIAL_KEY: String = "cloud.session.token"

/** Safe UTF-8 ceiling for ticket attachments (Worker rejects payloads above 200 KiB). */
const val MAX_TICKET_ATTACHMENT_BYTES: Int = 195 * 1024

/** Safe character ceiling for AI crash context (Worker accepts up to 6000 chars). */
const val MAX_AI_CRASH_CHARS: Int = 5800

private const val MAX_AI_MESSAGE_CHARS = 3000
private const val MAX_AI_MESSAGES = 12
private const val CONNECT_TIMEOUT_MS = 8_000L
private const val REST_REQUEST_TIMEOUT_MS = 15_000L
private const val AI_REQUEST_TIMEOUT_MS = 45_000L

/**
 * Thin HTTP client for the Lumen Cloud Worker API (`cloud/src/index.ts`).
 *
 * Shares the launcher's single [HttpClient] from `ServiceRegistry`, persists session tokens
 * strictly through [CredentialStore] (DPAPI on Windows), never stores passwords or owner
 * bootstrap secrets, and scrubs all outgoing messages, attachments, and crash snippets through
 * [SensitiveDataRedactor].
 */
class CloudClient(
    private val client: HttpClient,
    private val credentials: CredentialStore,
    private val json: Json = defaultJson(),
    private val baseUrlProvider: () -> String = { ReleaseConfig.cloudUrl() },
    private val extraSecretsProvider: () -> Collection<String> = { emptyList() },
) {
    fun currentBaseUrl(): String = ReleaseConfig.normalizeCloudUrl(baseUrlProvider())

    fun isConfigured(): Boolean = currentBaseUrl().isNotEmpty()

    fun hasStoredToken(): Boolean = loadToken() != null

    /** Returns the active DPAPI session token exclusively for redacting logs and support bundles. */
    fun storedTokenForRedaction(): String? = loadToken()

    /** Best-effort connectivity check against `GET /api/health`. */
    suspend fun health(): Boolean = withContext(Dispatchers.IO) {
        val base = currentBaseUrl()
        if (base.isEmpty()) return@withContext false
        runCatching {
            val response = client.get("$base/api/health") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
            }
            response.status.isSuccess()
        }.getOrDefault(false)
    }

    suspend fun register(username: String, password: String): CloudUser = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val body = json.encodeToString(
            AuthCredentialsRequest.serializer(),
            AuthCredentialsRequest(username = username.trim(), password = password),
        )
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/auth/register") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        val parsed = decodeOrThrow(response, AuthSessionResponse.serializer(), clearTokenOn401 = false)
        if (parsed.token.isBlank() || parsed.user == null) {
            throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
        }
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, parsed.token)
        parsed.user
    }

    suspend fun login(username: String, password: String): CloudUser = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val body = json.encodeToString(
            AuthCredentialsRequest.serializer(),
            AuthCredentialsRequest(username = username.trim(), password = password),
        )
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/auth/login") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        val parsed = decodeOrThrow(response, AuthSessionResponse.serializer(), clearTokenOn401 = false)
        if (parsed.token.isBlank() || parsed.user == null) {
            throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
        }
        credentials.save(CLOUD_SESSION_CREDENTIAL_KEY, parsed.token)
        parsed.user
    }

    /** Revokes the remote session when reachable and always removes the local DPAPI token. */
    suspend fun logout() = withContext(Dispatchers.IO) {
        val base = currentBaseUrl()
        val token = loadToken()
        try {
            if (base.isNotEmpty() && token != null) {
                runCatching {
                    client.post("$base/api/auth/logout") {
                        configureCall(REST_REQUEST_TIMEOUT_MS)
                        header(HttpHeaders.Authorization, "Bearer $token")
                    }
                }
            }
        } finally {
            runCatching { credentials.delete(CLOUD_SESSION_CREDENTIAL_KEY) }
        }
    }

    suspend fun getMe(): CloudUser = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.get("$base/api/auth/me") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        val parsed = decodeOrThrow(response, MeResponse.serializer(), clearTokenOn401 = true)
        parsed.user ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    /**
     * One-time owner bootstrap claim.
     *
     * [bootstrapSecret] lives only in memory for the duration of this HTTP call and is never
     * written to disk, logs, or credential storage.
     */
    suspend fun claimOwner(bootstrapSecret: String): CloudUser = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val body = json.encodeToString(
            ClaimOwnerRequest.serializer(),
            ClaimOwnerRequest(secret = bootstrapSecret.trim()),
        )
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/auth/claim-owner") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        val parsed = decodeOrThrow(response, MeResponse.serializer(), clearTokenOn401 = true)
        parsed.user ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    suspend fun createTicket(
        subject: String,
        message: String,
        attachmentFilename: String? = null,
        attachmentContent: String? = null,
    ): CloudTicketDetail = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val secrets = buildSecretsList(token)
        val safeSubject = redactOutgoing(subject.trim(), secrets)
        val safeMessage = redactOutgoing(message.trim(), secrets)
        val attachment = if (!attachmentFilename.isNullOrBlank() && !attachmentContent.isNullOrBlank()) {
            val safeName = Sanitizers.fileName(attachmentFilename) ?: "support-report.txt"
            val safeText = SupportBundleExporter.truncateUtf8(
                redactOutgoing(attachmentContent, secrets),
                MAX_TICKET_ATTACHMENT_BYTES,
            )
            CreateTicketAttachmentPayload(filename = safeName, contentText = safeText)
        } else {
            null
        }
        val body = json.encodeToString(
            CreateTicketRequest.serializer(),
            CreateTicketRequest(subject = safeSubject, message = safeMessage, attachment = attachment),
        )
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/tickets") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        val parsed = decodeOrThrow(response, TicketDetailResponse.serializer(), clearTokenOn401 = true)
        val ticket = parsed.ticket
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
        CloudTicketDetail(ticket = ticket, messages = parsed.messages, attachments = parsed.attachments)
    }

    suspend fun myTickets(): List<CloudTicket> = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.get("$base/api/tickets/my") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        decodeOrThrow(response, TicketListResponse.serializer(), clearTokenOn401 = true).tickets
    }

    suspend fun getTicket(ticketId: Long): CloudTicketDetail = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.get("$base/api/tickets/$ticketId") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        val parsed = decodeOrThrow(response, TicketDetailResponse.serializer(), clearTokenOn401 = true)
        val ticket = parsed.ticket
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
        CloudTicketDetail(ticket = ticket, messages = parsed.messages, attachments = parsed.attachments)
    }

    suspend fun postTicketMessage(ticketId: Long, bodyText: String): Pair<CloudTicketMessage, CloudTicket> =
        withContext(Dispatchers.IO) {
            val base = requireBaseUrl()
            val token = requireToken()
            val secrets = buildSecretsList(token)
            val safeBody = redactOutgoing(bodyText.trim(), secrets)
            val payload = json.encodeToString(
                TicketReplyRequest.serializer(),
                TicketReplyRequest(body = safeBody),
            )
            val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
                client.post("$base/api/tickets/$ticketId/messages") {
                    configureCall(REST_REQUEST_TIMEOUT_MS)
                    header(HttpHeaders.Authorization, "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }
            }
            val parsed = decodeOrThrow(response, TicketReplyResponse.serializer(), clearTokenOn401 = true)
            val message = parsed.message
            val ticket = parsed.ticket
            if (message == null || ticket == null) {
                throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
            }
            message to ticket
        }

    suspend fun closeTicket(ticketId: Long): CloudTicket = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/tickets/$ticketId/close") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        decodeOrThrow(response, TicketMutationResponse.serializer(), clearTokenOn401 = true).ticket
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    suspend fun reopenTicket(ticketId: Long): CloudTicket = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/tickets/$ticketId/reopen") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        decodeOrThrow(response, TicketMutationResponse.serializer(), clearTokenOn401 = true).ticket
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    suspend fun staffTickets(status: CloudTicketStatus? = null): List<CloudTicket> =
        withContext(Dispatchers.IO) {
            val base = requireBaseUrl()
            val token = requireToken()
            val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
                client.get("$base/api/staff/tickets") {
                    configureCall(REST_REQUEST_TIMEOUT_MS)
                    header(HttpHeaders.Authorization, "Bearer $token")
                    if (status != null) {
                        parameter("status", status.wireValue)
                    }
                }
            }
            decodeOrThrow(response, TicketListResponse.serializer(), clearTokenOn401 = true).tickets
        }

    suspend fun claimTicket(ticketId: Long): CloudTicket = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/staff/tickets/$ticketId/claim") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        decodeOrThrow(response, TicketMutationResponse.serializer(), clearTokenOn401 = true).ticket
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    suspend fun searchUsers(query: String = ""): List<CloudUser> = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.get("$base/api/admin/users") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
                if (query.isNotBlank()) {
                    parameter("q", query.trim())
                }
            }
        }
        decodeOrThrow(response, UserListResponse.serializer(), clearTokenOn401 = true).users
    }

    suspend fun setUserRole(
        userId: Long? = null,
        username: String? = null,
        role: CloudRole,
    ): CloudUser = withContext(Dispatchers.IO) {
        require(role == CloudRole.USER || role == CloudRole.HELPER) {
            "Only USER and HELPER roles may be assigned via admin API."
        }
        require(userId != null || !username.isNullOrBlank()) {
            "Either userId or username must be supplied."
        }
        val base = requireBaseUrl()
        val token = requireToken()
        val payload = json.encodeToString(
            SetRoleRequest.serializer(),
            SetRoleRequest(
                userId = userId,
                username = username?.trim()?.takeIf { it.isNotEmpty() },
                role = role,
            ),
        )
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/admin/roles") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        }
        decodeOrThrow(response, MeResponse.serializer(), clearTokenOn401 = true).user
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    suspend fun aiChat(
        messages: List<CloudAiMessage>,
        context: CloudAiContext? = null,
    ): CloudAiReply = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val secrets = buildSecretsList(token)
        val safeMessages = messages
            .filter { it.role == "user" || it.role == "assistant" }
            .takeLast(MAX_AI_MESSAGES)
            .map { msg ->
                val scrubbed = redactOutgoing(msg.content.trim(), secrets)
                msg.copy(content = scrubbed.take(MAX_AI_MESSAGE_CHARS))
            }
            .filter { it.content.isNotBlank() }

        val safeContext = context?.let { ctx ->
            val scrubbedCrash = ctx.crashSnippet?.takeIf { it.isNotBlank() }?.let { raw ->
                redactOutgoing(raw, secrets).take(MAX_AI_CRASH_CHARS)
            }
            CloudAiContext(
                mcVersion = ctx.mcVersion?.trim()?.takeIf { it.isNotEmpty() },
                loader = ctx.loader?.trim()?.takeIf { it.isNotEmpty() },
                mods = ctx.mods.take(120).map { redactOutgoing(it.trim(), secrets).take(80) }.filter { it.isNotEmpty() },
                crashSnippet = scrubbedCrash,
            )
        }

        val payload = json.encodeToString(
            AiChatRequest.serializer(),
            AiChatRequest(messages = safeMessages, context = safeContext),
        )
        val response = executeRequest(AI_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/ai/chat") {
                configureCall(AI_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        }
        val parsed = decodeOrThrow(response, AiChatResponse.serializer(), clearTokenOn401 = true)
        CloudAiReply(reply = parsed.reply, remainingToday = parsed.remainingToday)
    }

    /** Public lookup of the active owner announcement (no sign-in required). */
    suspend fun getActiveAnnouncement(): CloudAnnouncement? = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.get("$base/api/announcements/active") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
            }
        }
        decodeOrThrow(response, ActiveAnnouncementResponse.serializer(), clearTokenOn401 = false).announcement
    }

    /** Publish a new Home banner announcement (owner only). Deactivates previous active announcements. */
    suspend fun publishAnnouncement(
        title: String,
        body: String,
        ctaLabel: String? = null,
        ctaUrl: String? = null,
    ): CloudAnnouncement = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val secrets = buildSecretsList(token)
        val safeTitle = redactOutgoing(title.trim(), secrets).take(80)
        val safeBody = redactOutgoing(body.trim(), secrets).take(280)
        if (safeTitle.isEmpty()) {
            throw CloudException(CloudErrorKind.VALIDATION, "invalid_title", status = 400)
        }
        if (safeBody.isEmpty()) {
            throw CloudException(CloudErrorKind.VALIDATION, "invalid_body", status = 400)
        }
        val safeLabel = ctaLabel?.trim()?.takeIf { it.isNotEmpty() }?.let {
            redactOutgoing(it, secrets).take(32)
        }
        val safeUrl = ctaUrl?.trim()?.takeIf { it.isNotEmpty() }?.also { candidate ->
            if (!UrlSafety.isSafePublicHttpsUrl(candidate)) {
                throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_cta_url",
                    status = 400,
                    message = "Announcement CTA URL must be a valid public https:// URL.",
                )
            }
        }
        val payload = json.encodeToString(
            PublishAnnouncementRequest.serializer(),
            PublishAnnouncementRequest(
                title = safeTitle,
                body = safeBody,
                ctaLabel = safeLabel,
                ctaUrl = safeUrl,
            ),
        )
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.post("$base/api/admin/announcements") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }
        }
        decodeOrThrow(response, ActiveAnnouncementResponse.serializer(), clearTokenOn401 = true).announcement
            ?: throw CloudException(CloudErrorKind.SERVER_ERROR, "invalid_response", response.status.value)
    }

    /** Deactivate an existing announcement by id (owner only). */
    suspend fun deleteAnnouncement(id: String) = withContext(Dispatchers.IO) {
        val base = requireBaseUrl()
        val token = requireToken()
        val cleanId = id.trim()
        if (!ANNOUNCEMENT_ID_REGEX.matches(cleanId)) {
            throw CloudException(CloudErrorKind.VALIDATION, "invalid_announcement_id", status = 400)
        }
        val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
            client.delete("$base/api/admin/announcements/$cleanId") {
                configureCall(REST_REQUEST_TIMEOUT_MS)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        decodeOrThrow(response, DeleteAnnouncementResponse.serializer(), clearTokenOn401 = true)
        Unit
    }

    /** Publish a sanitized modpack manifest and receive a short `LMN-XXXX` share code. */
    suspend fun shareModpack(manifest: CloudShareManifest): CloudSharedModpack =
        withContext(Dispatchers.IO) {
            val base = requireBaseUrl()
            val token = requireToken()
            val secrets = buildSecretsList(token)
            val payload = json.encodeToString(
                SharePackRequest.serializer(),
                buildSanitizedShareRequest(manifest, secrets),
            )
            val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
                client.post("$base/api/packs/share") {
                    configureCall(REST_REQUEST_TIMEOUT_MS)
                    header(HttpHeaders.Authorization, "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }
            }
            val parsed = decodeOrThrow(response, SharePackResponse.serializer(), clearTokenOn401 = true)
            parsed.pack ?: throw CloudException(
                CloudErrorKind.SERVER_ERROR,
                "invalid_response",
                response.status.value,
            )
        }

    /** Update an existing shared modpack manifest (`PUT /api/packs/:code`, author or owner only). */
    suspend fun updateSharedModpack(code: String, manifest: CloudShareManifest): CloudSharedModpack =
        withContext(Dispatchers.IO) {
            val base = requireBaseUrl()
            val token = requireToken()
            val normalized = LumenShareService.normalizeShareCode(code)
                ?: throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_share_code",
                    status = 400,
                    message = "Share code must match format LMN-XXXX.",
                )
            val secrets = buildSecretsList(token)
            val payload = json.encodeToString(
                SharePackRequest.serializer(),
                buildSanitizedShareRequest(manifest, secrets),
            )
            val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
                client.put("$base/api/packs/$normalized") {
                    configureCall(REST_REQUEST_TIMEOUT_MS)
                    header(HttpHeaders.Authorization, "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }
            }
            val parsed = decodeOrThrow(response, SharePackResponse.serializer(), clearTokenOn401 = true)
            parsed.pack ?: throw CloudException(
                CloudErrorKind.SERVER_ERROR,
                "invalid_response",
                response.status.value,
            )
        }

    private fun buildSanitizedShareRequest(
        manifest: CloudShareManifest,
        secrets: List<String>,
    ): SharePackRequest {
        val safeTitle = redactOutgoing(manifest.title.trim(), secrets)
            .ifBlank { "Shared pack" }
            .let { if (it.length < 2) "$it Pack" else it }
            .take(80)
        val safeDescription = manifest.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
            redactOutgoing(it, secrets).take(500)
        }
        val safeMods = manifest.mods.take(500).mapNotNull { entry ->
            val src = entry.source.trim().lowercase()
            if (src != "modrinth" && src != "curseforge") return@mapNotNull null
            val projectId = entry.projectId.trim().take(64)
            if (projectId.isEmpty()) return@mapNotNull null
            val name = redactOutgoing(entry.name.trim(), secrets).ifBlank { projectId }.take(120)
            val leafFile = LumenShareService.sanitizeLeafFileName(entry.fileName)
            CloudShareModEntry(
                source = src,
                projectId = projectId,
                name = name,
                versionId = entry.versionId?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
                versionNumber = entry.versionNumber?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
                fileName = leafFile,
            )
        }
        return SharePackRequest(
            title = safeTitle,
            description = safeDescription,
            mcVersion = manifest.mcVersion.trim().take(32),
            loader = manifest.loader.trim().lowercase().ifBlank { "vanilla" }.take(32),
            loaderVersion = manifest.loaderVersion?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
            mods = safeMods,
        )
    }

    /** Public lookup of a shared modpack manifest by `LMN-XXXX` code (no sign-in required). */
    suspend fun fetchSharedModpack(code: String): CloudSharedModpack =
        withContext(Dispatchers.IO) {
            val base = requireBaseUrl()
            val normalized = LumenShareService.normalizeShareCode(code)
                ?: throw CloudException(
                    CloudErrorKind.VALIDATION,
                    "invalid_share_code",
                    status = 400,
                    message = "Share code must match format LMN-XXXX.",
                )
            val response = executeRequest(REST_REQUEST_TIMEOUT_MS) {
                client.get("$base/api/packs/$normalized") {
                    configureCall(REST_REQUEST_TIMEOUT_MS)
                }
            }
            val parsed = decodeOrThrow(response, GetSharedPackResponse.serializer(), clearTokenOn401 = false)
            parsed.pack ?: throw CloudException(
                CloudErrorKind.SERVER_ERROR,
                "invalid_response",
                response.status.value,
            )
        }

    // -- internals -----------------------------------------------------------

    private fun requireBaseUrl(): String {
        val base = currentBaseUrl()
        if (base.isEmpty()) {
            throw CloudException(CloudErrorKind.NOT_CONFIGURED, "cloud_not_configured")
        }
        return base
    }

    private fun loadToken(): String? =
        runCatching { credentials.load(CLOUD_SESSION_CREDENTIAL_KEY) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun requireToken(): String =
        loadToken() ?: throw CloudException(CloudErrorKind.UNAUTHORIZED, "unauthorized", status = 401)

    private fun buildSecretsList(sessionToken: String?): List<String> =
        buildList {
            addAll(extraSecretsProvider())
            if (!sessionToken.isNullOrBlank()) add(sessionToken)
        }

    private fun redactOutgoing(text: String, extraSecrets: Collection<String>): String =
        SensitiveDataRedactor.redact(text, extraSecrets = extraSecrets)

    private fun HttpRequestBuilder.configureCall(requestTimeoutMs: Long) {
        // Guard against plain test HttpClients that do not install HttpRequestRetry / HttpTimeout.
        if (client.pluginOrNull(HttpRequestRetry) != null) {
            retry { maxRetries = 0 }
        }
        if (client.pluginOrNull(HttpTimeout) != null) {
            timeout {
                connectTimeoutMillis = CONNECT_TIMEOUT_MS
                socketTimeoutMillis = requestTimeoutMs
                requestTimeoutMillis = requestTimeoutMs
            }
        }
    }

    private suspend fun executeRequest(
        timeoutMs: Long,
        block: suspend () -> HttpResponse,
    ): HttpResponse {
        try {
            return block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: HttpRequestTimeoutException) {
            throw CloudException(CloudErrorKind.OFFLINE, "timeout", message = e.message ?: "timeout")
        } catch (e: UnresolvedAddressException) {
            throw CloudException(CloudErrorKind.OFFLINE, "unresolved_host", message = e.message ?: "offline")
        } catch (e: IOException) {
            throw CloudException(CloudErrorKind.OFFLINE, "network_error", message = e.message ?: "offline")
        } catch (t: Throwable) {
            if (timeoutMs > 0 && t.cause is IOException) {
                throw CloudException(CloudErrorKind.OFFLINE, "network_error", message = t.message ?: "offline")
            }
            throw t
        }
    }

    private suspend fun <T> decodeOrThrow(
        response: HttpResponse,
        serializer: kotlinx.serialization.KSerializer<T>,
        clearTokenOn401: Boolean,
    ): T {
        val rawBody = runCatching { response.bodyAsText() }.getOrDefault("")
        val status = response.status.value
        if (response.status.isSuccess()) {
            return try {
                json.decodeFromString(serializer, rawBody)
            } catch (t: Throwable) {
                throw CloudException(
                    CloudErrorKind.SERVER_ERROR,
                    "invalid_response",
                    status = status,
                    message = t.message ?: "invalid_response",
                )
            }
        }

        val envelope = runCatching { json.decodeFromString(CloudErrorEnvelope.serializer(), rawBody) }.getOrNull()
        val code = envelope?.error?.code?.takeIf { it.isNotBlank() }
            ?: envelope?.code?.takeIf { it.isNotBlank() }
            ?: "http_$status"
        val message = envelope?.error?.message?.takeIf { it.isNotBlank() } ?: code

        if (status == 401 && clearTokenOn401) {
            runCatching { credentials.delete(CLOUD_SESSION_CREDENTIAL_KEY) }
        }

        val kind = when {
            status == 400 -> CloudErrorKind.VALIDATION
            status == 401 -> CloudErrorKind.UNAUTHORIZED
            status == 403 -> CloudErrorKind.FORBIDDEN
            status == 404 -> CloudErrorKind.NOT_FOUND
            status == 409 -> CloudErrorKind.CONFLICT
            status == 413 -> CloudErrorKind.PAYLOAD_TOO_LARGE
            status == 429 -> CloudErrorKind.RATE_LIMITED
            status == 503 && code == "ai_not_configured" -> CloudErrorKind.AI_NOT_CONFIGURED
            else -> CloudErrorKind.SERVER_ERROR
        }
        throw CloudException(
            kind = kind,
            serverCode = code,
            status = status,
            message = message,
            remainingToday = envelope?.remainingToday,
        )
    }

    companion object {
        private val ANNOUNCEMENT_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
            isLenient = true
        }
    }
}
