package com.lumen.launcher.auth

import kotlinx.serialization.Serializable
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Account model used by the whole auth subsystem and by the launch layer.
 *
 * Every type here is `@Serializable` so the encrypted credential blob can carry a whole
 * session without a parallel DTO — there is exactly one shape for "who is signed in".
 */

/** A skin attached to a profile. [variant]/[alias] are `classic` or `slim`. */
@Serializable
data class SkinEntry(
    val id: String,
    val state: String,
    val url: String,
    val variant: String,
    /** Human-readable model name shown in the UI (`classic` / `slim`); may be absent. */
    val alias: String? = null,
)

/** A cape attached to a profile. */
@Serializable
data class CapeEntry(
    val id: String,
    val state: String,
    val url: String,
    val alias: String? = null,
)

/**
 * The Minecraft profile behind an account: the identity the game itself sees.
 *
 * [uuid] is Mojang's undashed 32-hex profile id (that is what the `.json` profile endpoint
 * returns and what the game accepts on the command line).
 */
@Serializable
data class MinecraftProfile(
    val uuid: String,
    val name: String,
    val skins: List<SkinEntry> = emptyList(),
    val capes: List<CapeEntry> = emptyList(),
)

/**
 * A signed-in session: the Minecraft access token plus everything needed to re-derive it.
 *
 * [expiresAt] is an epoch-millis deadline for [accessToken]. [refreshToken] (the Microsoft
 * OAuth refresh token) is what makes a session survive launcher restarts; without it the
 * user must sign in again.
 *
 * [userType] is `msa` for a real Microsoft account and `legacy` for offline mode — the launch
 * layer passes it through as `auth_user_type`, so it lives here instead of being re-derived
 * from the token string at every call site.
 */
@Serializable
data class AuthSession(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAt: Long,
    val profile: MinecraftProfile,
    val xuid: String = "",
    val userHash: String = "",
    val userType: String = "msa",
) {

    /**
     * True when the token is dead or about to die. The safety margin keeps a session that
     * expires mid-download from failing at game start.
     */
    val isExpired: Boolean
        get() = System.currentTimeMillis() >= expiresAt - EXPIRY_MARGIN_MS

    /** `expiresAt` minus the margin, clamped so an offline session never overflows. */
    val refreshableAt: Long
        get() = (expiresAt - EXPIRY_MARGIN_MS).coerceAtLeast(0L)

    companion object {
        /** Refresh this long before the hard deadline. */
        const val EXPIRY_MARGIN_MS: Long = 120_000L

        /** A session that never expires — offline mode only. */
        fun neverExpiring(
            accessToken: String,
            profile: MinecraftProfile,
            userType: String = "legacy",
        ): AuthSession = AuthSession(
            accessToken = accessToken,
            refreshToken = null,
            expiresAt = Long.MAX_VALUE,
            profile = profile,
            userType = userType,
        )
    }
}

/** What the UI renders in the account chip. */
sealed interface AuthState {

    /** Nobody is signed in — the account chip shows "Войти". */
    data object Offline : AuthState

    /** A usable session exists. */
    data class SignedIn(val session: AuthSession) : AuthState

    /**
     * The device-code flow is running: show [userCode] and [verificationUri], count down
     * from [expiresInSeconds].
     */
    data class DeviceCodePending(
        val userCode: String,
        val verificationUri: String,
        val expiresInSeconds: Int,
    ) : AuthState
}

/**
 * Offline ("пиратский") account: just a nickname.
 *
 * The UUID scheme is the one Minecraft servers have used forever — a name-based v3 UUID over
 * `"OfflinePlayer:" + nickname`. Deriving it identically means a Lumen offline player is the
 * same player on every server that runs in offline mode.
 */
data class OfflineAccount(val nickname: String) {

    /** Hyphenated form, e.g. `069a79f4-44e9-4726-a5be-fca90e38aaf5`. */
    val uuid: UUID = offlineUuid(nickname)

    /** Undashed form, matching Mojang profile ids (`auth_uuid` on the command line). */
    val uuidHex: String get() = uuid.toString().replace("-", "")

    companion object {

        private const val OFFLINE_PREFIX = "OfflinePlayer:"

        fun offlineUuid(nickname: String): UUID =
            UUID.nameUUIDFromBytes((OFFLINE_PREFIX + nickname).toByteArray(StandardCharsets.UTF_8))
    }
}