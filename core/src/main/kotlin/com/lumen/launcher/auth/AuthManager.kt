package com.lumen.launcher.auth

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.auth.CredentialStore
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.LumenException
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Account subsystem façade. The UI talks only to this class; it never talks to Microsoft
 * directly and never handles a token itself.
 *
 * **Passwords are never stored anywhere, in any form.** Sign-in uses the OAuth device-code
 * flow, so the user types their code into Microsoft's own page and Lumen never sees a
 * password. The only thing persisted is a DPAPI-protected Microsoft refresh token plus a
 * cached UUID/name in [CredentialStore]; the SQLite database holds no credentials at all.
 */
class AuthManager(
    client: HttpClient,
    private val db: Db,
    store: CredentialStore? = null,
    /**
     * The launcher's own Azure application id. There is no default: an unset id makes the
     * Microsoft sign-in fail with a setup message instead of borrowing another product's
     * registration (see [MicrosoftAuthService]).
     */
    clientId: String = "",
) {

    private val log = Log.get("AuthManager")
    private val microsoft = MicrosoftAuthService(client = client, clientId = clientId, store = store)
    private val refreshMutex = Mutex()

    /**
     * Current account state for the account chip. Never throws for a missing session.
     *
     * An expired session is still reported as [AuthState.SignedIn] so the chip can show the
     * player's name while [ensureFresh] silently renews the token in the background.
     *
     * Exactly one account is active at a time. A stored Microsoft session wins; otherwise the
     * remembered offline nickname is restored; otherwise the state is [AuthState.Offline].
     * Signing in offline clears the Microsoft session and vice versa, so a restart can never
     * resurrect the account the user replaced.
     */
    fun state(): AuthState {
        val session = microsoft.loadPersisted()
        if (session != null) return AuthState.SignedIn(session)
        val nickname = rememberedOfflineNickname() ?: return AuthState.Offline
        return AuthState.SignedIn(offlineSession(nickname))
    }

    /**
     * Complete device-code sign-in.
     *
     * Requests a code, hands `(userCode, verificationUri)` to the UI immediately, then polls
     * until Microsoft confirms. The returned session is persisted before it reaches the UI,
     * so a crash right after sign-in does not lose the account.
     */
    suspend fun signInWithDeviceCode(
        onDeviceCode: suspend (String, String) -> Unit,
    ): AuthSession {
        val code = microsoft.requestDeviceCode()
        onDeviceCode(code.userCode, code.verificationUri)
        val session = microsoft.awaitAuthorization(code, onPending = {})
        microsoft.persist(session)
        forgetOffline()
        rememberNickname(session.profile.name)
        return session
    }

    /** Sign out: drop the encrypted token, the offline nickname and the cached identity. */
    suspend fun signOut() {
        microsoft.clearPersisted()
        forgetOffline()
        forgetNickname()
    }

    /**
     * Return a session with a live Minecraft token, refreshing it silently when needed.
     *
     * Concurrent callers (account panel + launch button) share one refresh: the mutex keeps
     * Microsoft from rotating the same refresh token twice and invalidating the first result.
     * Returns `null` when there is nothing to refresh or the refresh token is dead.
     */
    suspend fun ensureFresh(): AuthSession? = refreshMutex.withLock {
        val current = microsoft.loadPersisted() ?: return@withLock null

        if (!current.isExpired && current.accessToken.isNotBlank()) return@withLock current

        if (current.refreshToken.isNullOrBlank()) {
            log.warn("Сохранённая сессия без refresh-токена — нужен повторный вход")
            microsoft.clearPersisted()
            return@withLock null
        }

        try {
            val renewed = microsoft.refresh(current)
            microsoft.persist(renewed)
            renewed
        } catch (e: LumenException) {
            if (e.code == ErrorCode.AUTH) {
                // A dead refresh token is not a network blip: keep the account name but make
                // state() show that a new sign-in is required.
                log.warn("Обновление сессии невозможно: {}", e.userMessage)
                microsoft.clearPersisted()
            } else {
                log.warn("Не удалось обновить сессию: {}", e.userMessage)
            }
            null
        }
    }

    /**
     * Offline ("пиратский") account. UUID is the deterministic v3 offline UUID derived from
     * the nickname, and the fake access token is literally `"0"` — that is what vanilla
     * clients use when `user_type=legacy`.
     *
     * The nickname is not a secret, so it is persisted in `meta` and the account survives a
     * restart. It replaces any stored Microsoft session: the launcher keeps one active account,
     * and leaving both would bring the Microsoft one back on the next start.
     */
    fun offline(nickname: String): AuthSession {
        val error = validateNickname(nickname)
        if (error != null) {
            throw lumenError(ErrorCode.INCOMPATIBLE, error, RecoveryAction.ReopenSettings)
        }
        microsoft.clearPersisted()
        rememberOfflineNickname(nickname)
        rememberNickname(nickname)
        return offlineSession(nickname)
    }

    /** True for a session that was created by [offline] and never expires. */
    fun isOffline(session: AuthSession): Boolean = session.userType == OFFLINE_USER_TYPE

    private fun offlineSession(nickname: String): AuthSession {
        val account = OfflineAccount(nickname)
        return AuthSession.neverExpiring(
            accessToken = OFFLINE_TOKEN,
            profile = MinecraftProfile(uuid = account.uuidHex, name = nickname),
            userType = OFFLINE_USER_TYPE,
        )
    }

    /**
     * Validate a nickname before creating an offline account.
     * 3–16 characters, ASCII letters, digits and underscore only — the set Minecraft itself
     * accepts. Returns a Russian error string, or `null` when the nickname is valid.
     */
    fun validateNickname(nickname: String): String? = when {
        nickname.length < 3 -> "Никнейм слишком короткий: минимум 3 символа."
        nickname.length > 16 -> "Никнейм слишком длинный: максимум 16 символов."
        !nickname.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' } ->
            "В никнейме допустимы только латинские буквы, цифры и подчёркивание."
        else -> null
    }

    // -----------------------------------------------------------------------
    // Non-secret metadata only

    private fun rememberNickname(name: String) {
        if (name.isBlank()) return
        runCatching { Queries.setMeta(db, KEY_LAST_ACCOUNT, name) }
            .onFailure { log.warn("Не удалось запомнить имя аккаунта: {}", it.message) }
    }

    private fun forgetNickname() {
        runCatching { Queries.setMeta(db, KEY_LAST_ACCOUNT, "") }
            .onFailure { log.warn("Не удалось очистить имя аккаунта: {}", it.message) }
    }

    /** The offline nickname stored in `meta`, or `null` when there is none (or it is invalid). */
    private fun rememberedOfflineNickname(): String? = runCatching {
        Queries.getMeta(db, KEY_OFFLINE_ACCOUNT)
            ?.takeIf { it.isNotBlank() && validateNickname(it) == null }
    }.getOrNull()

    private fun rememberOfflineNickname(name: String) {
        runCatching { Queries.setMeta(db, KEY_OFFLINE_ACCOUNT, name) }
            .onFailure { log.warn("Не удалось сохранить офлайн-аккаунт: {}", it.message) }
    }

    private fun forgetOffline() {
        runCatching { Queries.setMeta(db, KEY_OFFLINE_ACCOUNT, "") }
            .onFailure { log.warn("Не удалось очистить офлайн-аккаунт: {}", it.message) }
    }

    /** Last displayed account name, used to prefill the login screen. Not a credential. */
    fun lastAccountName(): String? = runCatching {
        Queries.getMeta(db, KEY_LAST_ACCOUNT)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    companion object {
        private const val KEY_LAST_ACCOUNT = "auth.last.account"

        /** `meta` key holding the active offline nickname (not a secret). */
        private const val KEY_OFFLINE_ACCOUNT = "auth.offline.account"
        private const val OFFLINE_TOKEN = "0"
        private const val OFFLINE_USER_TYPE = "legacy"

        /** Root path is exposed for callers that want to construct a store in one line. */
        val credentialDir = AppPaths.root
    }
}