package com.lumen.launcher.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Account role returned by Lumen Cloud. */
@Serializable
enum class CloudRole {
    @SerialName("user")
    USER,

    @SerialName("helper")
    HELPER,

    @SerialName("owner")
    OWNER,
    ;

    /** True for users permitted to view and reply in the staff ticket queue. */
    val isStaff: Boolean
        get() = this == HELPER || this == OWNER

    /** True only for the single server owner account. */
    val isOwner: Boolean
        get() = this == OWNER
}

/** Lifecycle state of a support ticket in Lumen Cloud. */
@Serializable
enum class CloudTicketStatus(val wireValue: String) {
    @SerialName("open")
    OPEN("open"),

    @SerialName("in_progress")
    IN_PROGRESS("in_progress"),

    @SerialName("closed")
    CLOSED("closed"),
}

@Serializable
data class CloudUser(
    val id: Long,
    val username: String,
    val role: CloudRole = CloudRole.USER,
    val createdAt: Long? = null,
)

@Serializable
data class CloudTicket(
    val id: Long,
    val userId: Long,
    val authorUsername: String? = null,
    val subject: String,
    val status: CloudTicketStatus = CloudTicketStatus.OPEN,
    val assignedHelperId: Long? = null,
    val assignedHelperUsername: String? = null,
    val messageCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val closedBy: Long? = null,
)

@Serializable
data class CloudTicketMessage(
    val id: Long,
    val ticketId: Long,
    val senderId: Long,
    val senderUsername: String? = null,
    val senderRole: CloudRole = CloudRole.USER,
    val body: String,
    val createdAt: Long = 0L,
)

@Serializable
data class CloudTicketAttachment(
    val id: Long,
    val ticketId: Long,
    val filename: String,
    val contentText: String,
    val createdAt: Long = 0L,
)

data class CloudTicketDetail(
    val ticket: CloudTicket,
    val messages: List<CloudTicketMessage> = emptyList(),
    val attachments: List<CloudTicketAttachment> = emptyList(),
)

@Serializable
data class CloudAiMessage(
    val role: String,
    val content: String,
)

@Serializable
data class CloudAiContext(
    val mcVersion: String? = null,
    val loader: String? = null,
    val mods: List<String> = emptyList(),
    val crashSnippet: String? = null,
)

data class CloudAiReply(
    val reply: String,
    val remainingToday: Int,
)

// -- Wire DTOs matching cloud/src/index.ts ----------------------------------

@Serializable
internal data class AuthCredentialsRequest(
    val username: String,
    val password: String,
)

@Serializable
internal data class AuthSessionResponse(
    val ok: Boolean = false,
    val token: String = "",
    val expiresAt: Long = 0L,
    val user: CloudUser? = null,
)

@Serializable
internal data class MeResponse(
    val ok: Boolean = false,
    val user: CloudUser? = null,
)

@Serializable
internal data class ClaimOwnerRequest(
    val secret: String,
)

@Serializable
internal data class CreateTicketAttachmentPayload(
    val filename: String,
    val contentText: String,
)

@Serializable
internal data class CreateTicketRequest(
    val subject: String,
    val message: String,
    val attachment: CreateTicketAttachmentPayload? = null,
)

@Serializable
internal data class TicketDetailResponse(
    val ok: Boolean = false,
    val ticket: CloudTicket? = null,
    val messages: List<CloudTicketMessage> = emptyList(),
    val attachments: List<CloudTicketAttachment> = emptyList(),
)

@Serializable
internal data class TicketListResponse(
    val ok: Boolean = false,
    val tickets: List<CloudTicket> = emptyList(),
)

@Serializable
internal data class TicketReplyRequest(
    val body: String,
)

@Serializable
internal data class TicketReplyResponse(
    val ok: Boolean = false,
    val message: CloudTicketMessage? = null,
    val ticket: CloudTicket? = null,
)

@Serializable
internal data class TicketMutationResponse(
    val ok: Boolean = false,
    val ticket: CloudTicket? = null,
)

@Serializable
internal data class UserListResponse(
    val ok: Boolean = false,
    val users: List<CloudUser> = emptyList(),
)

@Serializable
internal data class SetRoleRequest(
    val userId: Long? = null,
    val username: String? = null,
    val role: CloudRole,
)

@Serializable
internal data class AiChatRequest(
    val messages: List<CloudAiMessage>,
    val context: CloudAiContext? = null,
)

@Serializable
internal data class AiChatResponse(
    val ok: Boolean = false,
    val reply: String = "",
    val remainingToday: Int = 0,
)

@Serializable
internal data class CloudErrorPayload(
    val code: String = "",
    val message: String = "",
)

@Serializable
internal data class CloudErrorEnvelope(
    val ok: Boolean = false,
    val code: String = "",
    val error: CloudErrorPayload? = null,
    val remainingToday: Int? = null,
)

// -- Lumen Share models (matching cloud/src/index.ts) -----------------------

@Serializable
data class CloudShareModEntry(
    val source: String,
    val projectId: String,
    val name: String,
    val versionId: String? = null,
    val versionNumber: String? = null,
    val fileName: String? = null,
)

@Serializable
data class CloudShareManifest(
    val formatVersion: Int = 1,
    val title: String,
    val description: String? = null,
    val mcVersion: String,
    val loader: String,
    val loaderVersion: String? = null,
    val mods: List<CloudShareModEntry> = emptyList(),
)

@Serializable
data class CloudSharedModpack(
    val code: String,
    val title: String,
    val mcVersion: String,
    val loader: String,
    val downloads: Int = 0,
    val version: Int = 1,
    val updatedAt: String? = null,
    val ownerUsername: String? = null,
    val createdAt: Long = 0L,
    val manifest: CloudShareManifest,
)

@Serializable
data class CloudAnnouncement(
    val id: String,
    val title: String,
    val body: String,
    val ctaLabel: String? = null,
    val ctaUrl: String? = null,
    val createdAt: String = "",
)

@Serializable
internal data class ActiveAnnouncementResponse(
    val ok: Boolean = false,
    val announcement: CloudAnnouncement? = null,
)

@Serializable
internal data class PublishAnnouncementRequest(
    val title: String,
    val body: String,
    val ctaLabel: String? = null,
    val ctaUrl: String? = null,
)

@Serializable
internal data class DeleteAnnouncementResponse(
    val ok: Boolean = false,
    val id: String = "",
)

@Serializable
internal data class SharePackRequest(
    val title: String,
    val description: String? = null,
    val mcVersion: String,
    val loader: String,
    val loaderVersion: String? = null,
    val mods: List<CloudShareModEntry>,
)

@Serializable
internal data class SharePackResponse(
    val ok: Boolean = false,
    val code: String = "",
    val pack: CloudSharedModpack? = null,
)

@Serializable
internal data class GetSharedPackResponse(
    val ok: Boolean = false,
    val pack: CloudSharedModpack? = null,
)

// -- Typed error hierarchy (UI localizes every kind in Strings.kt) ----------

enum class CloudErrorKind {
    NOT_CONFIGURED,
    OFFLINE,
    UNAUTHORIZED,
    FORBIDDEN,
    NOT_FOUND,
    CONFLICT,
    PAYLOAD_TOO_LARGE,
    RATE_LIMITED,
    AI_NOT_CONFIGURED,
    VALIDATION,
    SERVER_ERROR,
}

class CloudException(
    val kind: CloudErrorKind,
    val serverCode: String,
    val status: Int = 0,
    override val message: String = serverCode,
    val remainingToday: Int? = null,
) : RuntimeException(message)
