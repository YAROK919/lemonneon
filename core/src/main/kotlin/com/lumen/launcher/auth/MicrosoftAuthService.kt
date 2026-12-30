package com.lumen.launcher.auth

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.Retry
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readBytes
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.contentType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

/**
 * Real Microsoft account sign-in for Minecraft: the OAuth device-code flow, then the
 * Xbox Live → XSTS → Minecraft services token chain.
 *
 * Why device code and not an embedded browser login form: it is the only flow Microsoft
 * still supports for desktop apps without a client secret, and it never sees the user's
 * password — the user types the code into microsoft.com in their own browser. **No password
 * ever passes through this class, and none is ever stored** (see [CredentialStore]).
 *
 * Every public entry point is safe against network failure: transport errors surface as
 * [ErrorCode.NETWORK] with a retry action, auth rejections as [ErrorCode.AUTH] with
 * [RecoveryAction.Reauthenticate], so the UI always knows which button to show.
 */
class MicrosoftAuthService(
    private val client: HttpClient,
    /**
     * Public client id of the launcher's own Azure application (personal Microsoft accounts,
     * device-code flow — no client secret). Not a secret, but not interchangeable with someone
     * else's registration: `00000000402b5328` belongs to the official launcher and using it in
     * another product violates the Xbox Live terms. The id arrives from the settings or the
     * `LUMEN_MS_CLIENT_ID` environment variable; an empty value is a clear setup error, not a
     * silent failure (see [requireClientId]).
     */
    val clientId: String = "",
    /**
     * Token storage. `null` means "this service only lives in memory": nothing is persisted
     * and each launcher start needs a new device code. [AuthManager] always passes a store.
     */
    private val store: CredentialStore? = null,
    private val sessionServer: SessionServerClient = SessionServerClient(client),
) {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
        encodeDefaults = true
    }

    // -----------------------------------------------------------------------
    // 1. Device code

    /**
     * Ask Microsoft for a fresh device code.
     *
     * Form-encoded POST, not JSON: `client_id` and `scope` are OAuth form fields, and the
     * response carries the code to show, the URL to open, and the polling interval.
     */
    suspend fun requestDeviceCode(): DeviceCodeResponse = network {
        val id = requireClientId()
        val response = client.post(DEVICE_CODE_URL) {
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("client_id", id)
                        append("scope", SCOPE)
                    },
                ),
            )
        }
        val body = response.bodyAsText()
        if (response.status.value != 200) {
            // A 400 here is usually a configuration problem (invalid_client,
            // unauthorized_client), not a network one; the AAD error code names it exactly.
            val error = runCatching { json.decodeFromString<MsTokenResponse>(body) }.getOrNull()
            val detail = listOfNotNull(
                error?.error?.takeIf { it.isNotBlank() },
                error?.errorDescription?.takeIf { it.isNotBlank() }?.take(200),
            ).joinToString(": ")
            val hint = if (error?.error == "invalid_client" || error?.error == "unauthorized_client") {
                " Проверьте, что client id принадлежит публичному приложению Microsoft с " +
                    "включённым потоком кода устройства (device code flow)."
            } else {
                ""
            }
            throw lumenError(
                ErrorCode.NETWORK,
                "Microsoft отклонил запрос кода входа (HTTP ${response.status.value}" +
                    (detail.takeIf { it.isNotEmpty() }?.let { ": $it" } ?: "") + ").$hint Попробуйте снова.",
                RecoveryAction.Retry,
                cause = null,
            )
        }
        val parsed = json.decodeFromString<DeviceCodeResponse>(body)
        if (parsed.deviceCode.isBlank() || parsed.userCode.isBlank()) {
            throw lumenError(
                ErrorCode.NETWORK,
                "Не удалось прочитать код входа из ответа Microsoft. Попробуйте снова.",
                RecoveryAction.Retry,
            )
        }
        parsed
    }

    /**
     * Poll the token endpoint until the user finishes signing in, the code expires, or the
     * user declines.
     *
     * [onPending] is called every poll while the answer is still `authorization_pending`, so
     * the UI can animate a "ждём подтверждения" state. The whole wait is bounded by the
     * code's `expires_in`; `slow_down` permanently adds 5 seconds to the interval, as the
     * OAuth device-code spec requires.
     */
    suspend fun awaitAuthorization(
        deviceCode: DeviceCodeResponse,
        onPending: suspend () -> Unit = {},
    ): AuthSession = network {
        val id = requireClientId()
        val deadline = System.currentTimeMillis() + deviceCode.expiresIn * 1000L
        var intervalMs = (if (deviceCode.interval > 0) deviceCode.interval else 5) * 1000L

        onPending()

        while (System.currentTimeMillis() < deadline && coroutineContext.isActive) {
            delay(intervalMs)

            val response = client.post(TOKEN_URL) {
                setBody(
                    FormDataContent(
                        Parameters.build {
                            append("grant_type", GRANT_DEVICE_CODE)
                            append("client_id", id)
                            append("device_code", deviceCode.deviceCode)
                        },
                    ),
                )
            }
            val body = response.bodyAsText()

            if (response.status.value == 200) {
                val tokens = json.decodeFromString<MsTokenResponse>(body)
                val msAccessToken = tokens.accessToken
                    ?: throw lumenError(
                        ErrorCode.AUTH,
                        "Microsoft вернул пустой ответ на вход. Попробуйте войти снова.",
                        RecoveryAction.Reauthenticate,
                    )
                return@network completeChain(
                    msAccessToken = msAccessToken,
                    refreshToken = tokens.refreshToken,
                )
            }

            when (val error = json.decodeFromString<MsTokenResponse>(body).error) {
                "authorization_pending" -> onPending()

                "slow_down" -> {
                    intervalMs += 5_000L
                    onPending()
                }

                "expired_token" -> throw lumenError(
                    ErrorCode.AUTH,
                    "Срок действия кода входа истёк. Запросите новый код и попробуйте снова.",
                    RecoveryAction.Reauthenticate,
                )

                "authorization_declined" -> throw lumenError(
                    ErrorCode.AUTH,
                    "Вход был отклонён или запрос кода отменён в браузере. Попробуйте снова.",
                    RecoveryAction.Reauthenticate,
                )

                "bad_verification_code" -> throw lumenError(
                    ErrorCode.AUTH,
                    "Microsoft не принял код устройства. Запросите новый код.",
                    RecoveryAction.Reauthenticate,
                )

                else -> throw lumenError(
                    ErrorCode.NETWORK,
                    "Ошибка входа Microsoft" + (error?.let { " ($it)" } ?: "") +
                        ". Проверьте подключение и попробуйте снова.",
                    RecoveryAction.Retry,
                )
            }
        }

        throw lumenError(
            ErrorCode.AUTH,
            "Время ожидания подтверждения входа истекло. Запросите новый код.",
            RecoveryAction.Reauthenticate,
        )
    }

    // -----------------------------------------------------------------------
    // 2. Token chain

    /** Exchange a Microsoft access token for an Xbox Live user token. JSON body, RPS auth. */
    suspend fun xboxLiveToken(msAccessToken: String): XboxToken = network {
        val payload = json.encodeToString(
            XboxAuthRequest.serializer(),
            XboxAuthRequest(
                properties = XboxProperties(
                    authMethod = "RPS",
                    siteName = "user.auth.xboxlive.com",
                    rpsTicket = "d=$msAccessToken",
                ),
                relyingParty = "http://auth.xboxlive.com",
            ),
        )
        val response = client.post(XBL_URL) {
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            setBody(payload)
        }
        val body = response.bodyAsText()
        if (response.status.value != 200) {
            throw lumenError(
                ErrorCode.AUTH,
                "Xbox Live не принял вход Microsoft (HTTP ${response.status.value}). " +
                    "Попробуйте войти заново.",
                RecoveryAction.Reauthenticate,
            )
        }
        val parsed = json.decodeFromString<XboxAuthResponse>(body)
        val userHash = parsed.displayClaims?.xui?.firstOrNull()?.userHash.orEmpty()
        val token = parsed.token
        if (token.isBlank() || userHash.isBlank()) {
            throw lumenError(
                ErrorCode.AUTH,
                "Xbox Live вернул неполный ответ. Попробуйте войти заново.",
                RecoveryAction.Reauthenticate,
            )
        }
        XboxToken(token = token, userHash = userHash, xuid = parsed.displayClaims?.xui?.firstOrNull()?.xuid ?: "")
    }

    /**
     * Trade the Xbox user token for an XSTS token scoped to Minecraft.
     *
     * HTTP 401 here is not a transport failure: it is Xbox's way of saying "this account
     * exists but cannot use Minecraft", and `XErr` names the exact reason. Each one maps to a
     * Russian explanation the user can act on.
     */
    suspend fun xstsToken(xblToken: String): XstsToken = network {
        val payload = json.encodeToString(
            XstsRequest.serializer(),
            XstsRequest(properties = XstsProperties(userTokens = listOf(xblToken))),
        )
        val response = client.post(XSTS_URL) {
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            setBody(payload)
        }
        val body = response.bodyAsText()

        if (response.status.value == 401) {
            val xerr = runCatching { json.decodeFromString<XstsError>(body).xerr }.getOrNull()
            throw xstsError(xerr)
        }
        if (response.status.value != 200) {
            throw lumenError(
                ErrorCode.AUTH,
                "Xbox Live отклонил авторизацию (HTTP ${response.status.value}). Попробуйте войти заново.",
                RecoveryAction.Reauthenticate,
            )
        }

        val parsed = json.decodeFromString<XboxAuthResponse>(body)
        val claims = parsed.displayClaims?.xui?.firstOrNull()
        if (parsed.token.isBlank() || claims?.userHash.isNullOrBlank()) {
            throw lumenError(
                ErrorCode.AUTH,
                "Xbox Live вернул неполный ответ. Попробуйте войти заново.",
                RecoveryAction.Reauthenticate,
            )
        }
        XstsToken(token = parsed.token, userHash = claims.userHash, xuid = claims.xuid ?: "")
    }

    /** XSTS token → Minecraft access token (lives ~24 h). */
    suspend fun minecraftToken(userHash: String, xstsToken: String): MinecraftToken = network {
        val payload = json.encodeToString(
            MinecraftLoginRequest.serializer(),
            MinecraftLoginRequest(identityToken = "XBL3.0 x=$userHash;$xstsToken"),
        )
        val response = client.post(MC_LOGIN_URL) {
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            setBody(payload)
        }
        val body = response.bodyAsText()
        if (response.status.value != 200) {
            val serverMessage = runCatching {
                json.decodeFromString<McServiceError>(body).messageOrNull()
            }.getOrNull()
            val detail = serverMessage?.take(300)?.let { " Ответ сервиса: $it" }.orEmpty()
            throw when (response.status.value) {
                401 -> lumenError(
                    ErrorCode.AUTH,
                    "Minecraft Services отклонил токен Xbox (HTTP 401). Это не сеть: вход " +
                        "нужно выполнить заново.$detail",
                    RecoveryAction.Reauthenticate,
                )

                403 -> lumenError(
                    ErrorCode.AUTH,
                    "Minecraft Services отказал во входе (HTTP 403). Обычно это значит одно из " +
                        "двух: у аккаунта нет лицензии Minecraft: Java Edition, либо приложение " +
                        "(client id), от имени которого выполняется вход, не одобрено Mojang — " +
                        "allow-list, заявка на aka.ms/mce-reviewappid. Подставить чужой client id " +
                        "на время разработки нельзя, это нарушение.$detail",
                    RecoveryAction.None,
                )

                else -> if (response.status.value >= 500) {
                    lumenError(
                        ErrorCode.NETWORK,
                        "Minecraft Services временно недоступен (HTTP ${response.status.value}). " +
                            "Попробуйте снова.$detail",
                        RecoveryAction.Retry,
                    )
                } else {
                    lumenError(
                        ErrorCode.AUTH,
                        "Minecraft Services не выдал токен (HTTP ${response.status.value}). " +
                            "Если у аккаунта нет Minecraft: Java Edition, вход невозможен.$detail",
                        RecoveryAction.Reauthenticate,
                    )
                }
            }
        }
        val parsed = json.decodeFromString<MinecraftTokenResponse>(body)
        if (parsed.accessToken.isBlank()) {
            throw lumenError(
                ErrorCode.AUTH,
                "Minecraft Services вернул пустой токен. Попробуйте войти заново.",
                RecoveryAction.Reauthenticate,
            )
        }
        MinecraftToken(
            accessToken = parsed.accessToken,
            expiresInSeconds = parsed.expiresIn ?: 86_400L,
        )
    }

    /**
     * The signed-in Minecraft profile: UUID, name, skins, capes.
     * A 404 means the Xbox account exists but owns no Minecraft licence.
     */
    suspend fun profile(mcAccessToken: String): MinecraftProfile = network {
        val response = client.get(PROFILE_URL) { bearerAuth(mcAccessToken) }
        if (response.status.value == 404) {
            throw lumenError(
                ErrorCode.AUTH,
                "У аккаунта нет лицензии Minecraft. Купите Minecraft: Java Edition на этом " +
                    "аккаунте Microsoft и войдите снова.",
                RecoveryAction.None,
            )
        }
        if (response.status.value == 401) {
            throw lumenError(
                ErrorCode.AUTH,
                "Minecraft Services отклонил сессию (HTTP 401): токен больше не действует. " +
                    "Войдите в аккаунт заново.",
                RecoveryAction.Reauthenticate,
            )
        }
        if (response.status.value == 403) {
            throw lumenError(
                ErrorCode.AUTH,
                "Minecraft Services не пустил к профилю (HTTP 403). Обычно это отсутствие " +
                    "лицензии Minecraft: Java Edition на аккаунте или ограничение самого аккаунта.",
                RecoveryAction.None,
            )
        }
        if (response.status.value != 200) {
            throw lumenError(
                ErrorCode.NETWORK,
                "Не удалось получить профиль Minecraft (HTTP ${response.status.value}). " +
                    "Попробуйте снова.",
                RecoveryAction.Retry,
            )
        }
        toProfile(json.decodeFromString<ProfileResponse>(response.bodyAsText()))
    }

    /**
     * Optional licence check against `/entitlements/mcstore`.
     * Returns `true` when the account holds at least one entitlement; an empty list or a
     * failed call returns `false` — callers treat this as informational, not authoritative.
     */
    suspend fun entitlements(mcAccessToken: String): Boolean = network {
        val response = client.get(ENTITLEMENTS_URL) { bearerAuth(mcAccessToken) }
        if (response.status.value != 200) return@network false
        val parsed = runCatching {
            json.decodeFromString<EntitlementsResponse>(response.bodyAsText())
        }.getOrNull() ?: return@network false
        parsed.items.isNotEmpty()
    }

    // -----------------------------------------------------------------------
    // 3. Refresh

    /**
     * Re-derive a whole session from the stored Microsoft refresh token.
     *
     * Runs the complete chain again (Xbox → XSTS → Minecraft → profile) because the Minecraft
     * access token cannot be refreshed on its own; only Microsoft can mint a new one. The
     * rotated refresh token is persisted immediately — Microsoft invalidates the old one.
     */
    suspend fun refresh(session: AuthSession): AuthSession = network {
        val id = requireClientId()
        val refreshToken = session.refreshToken
            ?: throw lumenError(
                ErrorCode.AUTH,
                "Сессия не содержит токена обновления. Войдите в аккаунт снова.",
                RecoveryAction.Reauthenticate,
            )

        val response = client.post(TOKEN_URL) {
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("grant_type", "refresh_token")
                        append("refresh_token", refreshToken)
                        append("client_id", id)
                        append("scope", SCOPE)
                    },
                ),
            )
        }
        val body = response.bodyAsText()
        if (response.status.value != 200) {
            val error = runCatching { json.decodeFromString<MsTokenResponse>(body).error }.getOrNull()
            if (error == "invalid_grant" || error == "interaction_required") {
                clearPersisted()
                throw lumenError(
                    ErrorCode.AUTH,
                    "Срок действия входа истёк или доступ отозван. Войдите в аккаунт снова.",
                    RecoveryAction.Reauthenticate,
                )
            }
            throw lumenError(
                ErrorCode.NETWORK,
                "Microsoft не продлил сессию (HTTP ${response.status.value}). Попробуйте снова.",
                RecoveryAction.Retry,
            )
        }

        val tokens = json.decodeFromString<MsTokenResponse>(body)
        val msAccessToken = tokens.accessToken
            ?: throw lumenError(
                ErrorCode.AUTH,
                "Microsoft вернул пустой ответ при продлении сессии. Войдите снова.",
                RecoveryAction.Reauthenticate,
            )

        val renewed = completeChain(
            msAccessToken = msAccessToken,
            refreshToken = tokens.refreshToken ?: refreshToken,
            fallbackProfile = session.profile,
        )
        persist(renewed)
        renewed
    }

    // -----------------------------------------------------------------------
    // 4. Persistence

    /**
     * Persist a session. The whole session is one encrypted JSON value; `ms.refresh` keeps a
     * separate copy of the refresh token and `ms.uuid`/`ms.name` cache the identity, so a
     * corrupt session blob still leaves enough to recover after a refresh.
     */
    fun persist(session: AuthSession) {
        val store = store ?: return
        store.save(KEY_SESSION, json.encodeToString(AuthSession.serializer(), session))
        session.refreshToken?.let { store.save(KEY_REFRESH, it) }
        store.save(KEY_UUID, session.profile.uuid)
        store.save(KEY_NAME, session.profile.name)
    }

    /**
     * Read the persisted session, or `null` when the user never signed in.
     *
     * A session recovered from the `ms.refresh` fallback comes back expired on purpose: it
     * carries the cached identity and nothing else, so [AuthManager.ensureFresh] is forced to
     * run the refresh chain before the game is launched.
     */
    fun loadPersisted(): AuthSession? {
        val store = store ?: return null

        val raw = store.load(KEY_SESSION)
        if (raw != null) {
            val parsed = runCatching { json.decodeFromString(AuthSession.serializer(), raw) }.getOrNull()
            if (parsed != null) return parsed
            // Corrupt blob: fall through to the refresh-token fallback below.
        }

        val refreshToken = store.load(KEY_REFRESH) ?: return null
        val uuid = store.load(KEY_UUID) ?: return null
        val name = store.load(KEY_NAME) ?: return null
        return AuthSession(
            accessToken = "",
            refreshToken = refreshToken,
            expiresAt = 0L,
            profile = MinecraftProfile(uuid = uuid, name = name),
        )
    }

    /** Drop every persisted credential. Called on sign-out and on a dead refresh token. */
    fun clearPersisted() {
        val store = store ?: return
        store.delete(KEY_SESSION)
        store.delete(KEY_REFRESH)
        store.delete(KEY_UUID)
        store.delete(KEY_NAME)
    }

    // -----------------------------------------------------------------------
    // 5. Skin texture and upload

    /**
     * Download the account's skin PNG so the UI can draw a real 3D preview.
     *
     * Goes through the public session server (the profile endpoint itself does not inline
     * image bytes), decodes the base64 `textures` property, then fetches the texture URL.
     * Returns `null` for a player with no skin — that is a normal state, not an error.
     */
    suspend fun skinTexture(profile: MinecraftProfile): ByteArray? {
        val textures = sessionServer.textures(profile.uuid) ?: return null
        val skinUrl = textures.skinUrl ?: return null
        return network {
            val response = client.get(skinUrl)
            if (response.status.value != 200) return@network null
            response.readBytes()
        }
    }

    /**
     * Upload a skin PNG. **Best-effort**: Mojang's endpoint is rate-limited and occasionally
     * returns 400 for otherwise valid files, so failures are logged and reported as `false`
     * instead of breaking the surrounding account flow.
     *
     * [variant] is `classic` or `slim`; anything else is normalised to `classic`.
     */
    suspend fun uploadSkin(mcAccessToken: String, file: Path, variant: String): Boolean = try {
        val png = Files.readAllBytes(file)
        if (png.size < 64) {
            log.warn("Файл скина {} подозрительно мал ({} байт)", file, png.size)
            false
        } else {
            val response = client.put(SKIN_UPLOAD_URL) {
                bearerAuth(mcAccessToken)
                setBody(
                    MultiPartFormDataContent(
                        formData {
                            append("variant", if (variant.equals("slim", ignoreCase = true)) "slim" else "classic")
                            append(
                                "file",
                                png,
                                Headers.build {
                                    append(HttpHeaders.ContentType, "image/png")
                                    append(HttpHeaders.ContentDisposition, "filename=\"skin.png\"")
                                },
                            )
                        },
                    ),
                )
            }
            if (response.status.value !in 200..299) {
                log.warn(
                    "Не удалось загрузить скин (HTTP {}): {}",
                    response.status.value,
                    response.bodyAsText(),
                )
                false
            } else {
                true
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        log.warn("Скин не загружен: {}", t.message ?: t.javaClass.simpleName)
        false
    }

    /** Convenience overload: uses the session's own token. */
    suspend fun uploadSkin(session: AuthSession, file: Path, variant: String): Boolean =
        uploadSkin(session.accessToken, file, variant)

    // -----------------------------------------------------------------------
    // internals

    /** Xbox → XSTS → Minecraft → profile. Shared by first sign-in and refresh. */
    private suspend fun completeChain(
        msAccessToken: String,
        refreshToken: String?,
        fallbackProfile: MinecraftProfile? = null,
    ): AuthSession {
        val xbl = xboxLiveToken(msAccessToken)
        val xsts = xstsToken(xbl.token)
        val mc = minecraftToken(xsts.userHash, xsts.token)
        val profile = if (fallbackProfile == null) {
            profile(mc.accessToken)
        } else {
            // A refresh must not fail only because the profile call hiccupped; the cached
            // identity is good enough for launching.
            runCatching { profile(mc.accessToken) }.getOrDefault(fallbackProfile)
        }

        return AuthSession(
            accessToken = mc.accessToken,
            refreshToken = refreshToken,
            expiresAt = System.currentTimeMillis() + mc.expiresInSeconds * 1000L,
            profile = profile,
            xuid = xsts.xuid.ifBlank { xbl.xuid },
            userHash = xsts.userHash.ifBlank { xbl.userHash },
            userType = "msa",
        )
    }

    private fun xstsError(xerr: Long?): com.lumen.launcher.util.LumenException = when (xerr) {
        2148916233L -> lumenError(
            ErrorCode.AUTH,
            "У этого аккаунта Microsoft нет профиля Xbox. Создайте его на xbox.com — без " +
                "профиля Xbox Live вход в Minecraft невозможен.",
            RecoveryAction.ReopenSettings,
        )

        2148916238L -> lumenError(
            ErrorCode.AUTH,
            "Это детский аккаунт. Родитель должен добавить его в семейную группу Microsoft " +
                "(family.microsoft.com) и разрешить Minecraft.",
            RecoveryAction.None,
        )

        2148916235L -> lumenError(
            ErrorCode.AUTH,
            "Xbox Live недоступен в вашем регионе, поэтому вход в Minecraft невозможен.",
            RecoveryAction.None,
        )

        2148916236L, 2148916237L -> lumenError(
            ErrorCode.AUTH,
            "Аккаунт требует подтверждения взрослого пользователя. Завершите проверку на " +
                "xbox.com и войдите снова.",
            RecoveryAction.ReopenSettings,
        )

        else -> lumenError(
            ErrorCode.AUTH,
            if (xerr == null) {
                "Xbox Live отклонил вход (HTTP 401 Unauthorized). Чаще всего это значит, что у " +
                    "аккаунта нет профиля Xbox: создайте его на xbox.com и войдите снова."
            } else {
                "Xbox Live отклонил вход (код $xerr). Проверьте настройки аккаунта Xbox и " +
                    "попробуйте снова."
            },
            RecoveryAction.Reauthenticate,
        )
    }

    private fun toProfile(response: ProfileResponse): MinecraftProfile = MinecraftProfile(
        uuid = response.id,
        name = response.name,
        skins = response.skins.map {
            SkinEntry(
                id = it.id.orEmpty(),
                state = it.state.orEmpty(),
                url = it.url.orEmpty(),
                variant = it.variant.orEmpty().lowercase(),
                alias = it.alias,
            )
        },
        capes = response.capes.map {
            CapeEntry(
                id = it.id.orEmpty(),
                state = it.state.orEmpty(),
                url = it.url.orEmpty(),
                alias = it.alias,
            )
        },
    )

    /**
     * The launcher's own Azure application id, or a setup error that says how to get one.
     *
     * Borrowing the official launcher's id is not an option: the Xbox Live terms tie the
     * registration to the product, and a mismatch is answered with a misleading 403 later in
     * the chain. Failing here, before any request, keeps the cause of that 403 visible.
     */
    private fun requireClientId(): String {
        val id = clientId.trim()
        if (id.isNotEmpty()) return id
        throw lumenError(
            ErrorCode.AUTH,
            "Вход через Microsoft не настроен: у лаунчера нет Application (client) ID " +
                "собственного приложения Azure. Зарегистрируйте приложение с личными аккаунтами " +
                "Microsoft (portal.azure.com → App registrations, включите «Allow public client " +
                "flows»), затем вставьте его client id в Настройках → Аккаунт или задайте " +
                "переменную окружения LUMEN_MS_CLIENT_ID.",
            RecoveryAction.ReopenSettings,
        )
    }

    /** Turns transport failures into a retryable network error, leaves our own errors alone. */
    private suspend fun <T> network(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: com.lumen.launcher.util.LumenException) {
        throw e
    } catch (e: IOException) {
        throw lumenError(
            ErrorCode.NETWORK,
            "Нет связи с серверами входа. Проверьте интернет-соединение и попробуйте снова.",
            RecoveryAction.Retry,
            e,
        )
    } catch (e: Throwable) {
        throw lumenError(
            ErrorCode.NETWORK,
            "Неожиданный сбой при обращении к серверам входа. Попробуйте снова.",
            RecoveryAction.Retry,
            e,
        )
    }

    // -----------------------------------------------------------------------
    // DTOs

    /** What Microsoft's device-code endpoint returns. [userCode] is what the user types. */
    @Serializable
    data class DeviceCodeResponse(
        @SerialName("device_code") val deviceCode: String,
        @SerialName("user_code") val userCode: String,
        @SerialName("verification_uri") val verificationUri: String,
        @SerialName("expires_in") val expiresIn: Int = 900,
        val interval: Int = 5,
        val message: String? = null,
    )

    /** Xbox Live user token plus the hash that must be sent back with the XSTS request. */
    data class XboxToken(val token: String, val userHash: String, val xuid: String = "") {
        /** `uhs`-less alias used when only the header form is needed. */
        val authorizationHeader: String get() = "XBL3.0 x=$userHash;$token"
    }

    /** XSTS token scoped to Minecraft Services. */
    data class XstsToken(val token: String, val userHash: String, val xuid: String = "")

    /** Minecraft services access token (about 24 hours). */
    data class MinecraftToken(val accessToken: String, val expiresInSeconds: Long)

    @Serializable
    private data class MsTokenResponse(
        @SerialName("access_token") val accessToken: String? = null,
        @SerialName("refresh_token") val refreshToken: String? = null,
        @SerialName("expires_in") val expiresIn: Long? = null,
        @SerialName("token_type") val tokenType: String? = null,
        val scope: String? = null,
        val error: String? = null,
        @SerialName("error_description") val errorDescription: String? = null,
    )

    @Serializable
    private data class XboxAuthRequest(
        @SerialName("Properties") val properties: XboxProperties,
        @SerialName("RelyingParty") val relyingParty: String,
        @SerialName("TokenType") val tokenType: String = "JWT",
    )

    @Serializable
    private data class XboxProperties(
        @SerialName("AuthMethod") val authMethod: String = "RPS",
        @SerialName("SiteName") val siteName: String = "user.auth.xboxlive.com",
        @SerialName("RpsTicket") val rpsTicket: String,
    )

    @Serializable
    private data class XstsRequest(
        @SerialName("Properties") val properties: XstsProperties,
        @SerialName("RelyingParty") val relyingParty: String = "rp://api.minecraftservices.com/",
        @SerialName("TokenType") val tokenType: String = "JWT",
    )

    @Serializable
    private data class XstsProperties(
        @SerialName("SandboxId") val sandboxId: String = "RETAIL",
        @SerialName("UserTokens") val userTokens: List<String>,
    )

    @Serializable
    private data class XboxAuthResponse(
        @SerialName("Token") val token: String = "",
        @SerialName("DisplayClaims") val displayClaims: DisplayClaims? = null,
        @SerialName("IssueInstant") val issueInstant: String? = null,
        @SerialName("NotAfter") val notAfter: String? = null,
    )

    @Serializable
    private data class DisplayClaims(
        @SerialName("xui") val xui: List<Xui> = emptyList(),
    )

    @Serializable
    private data class Xui(
        @SerialName("uhs") val userHash: String? = null,
        @SerialName("xid") val xuid: String? = null,
    )

    @Serializable
    private data class XstsError(
        @SerialName("Identity") val identity: String? = null,
        @SerialName("XErr") val xerr: Long? = null,
        @SerialName("Message") val message: String? = null,
        @SerialName("Redirect") val redirect: String? = null,
    )

    @Serializable
    private data class MinecraftLoginRequest(
        @SerialName("identityToken") val identityToken: String,
    )

    @Serializable
    private data class MinecraftTokenResponse(
        @SerialName("access_token") val accessToken: String = "",
        @SerialName("expires_in") val expiresIn: Long? = null,
        @SerialName("username") val username: JsonElement? = null,
    )

    @Serializable
    private data class ProfileResponse(
        val id: String = "",
        val name: String = "",
        val skins: List<ProfileSkin> = emptyList(),
        val capes: List<ProfileCape> = emptyList(),
    )

    @Serializable
    private data class ProfileSkin(
        val id: String? = null,
        val state: String? = null,
        val url: String? = null,
        val variant: String? = null,
        val alias: String? = null,
    )

    @Serializable
    private data class ProfileCape(
        val id: String? = null,
        val state: String? = null,
        val url: String? = null,
        val alias: String? = null,
    )

    /**
     * Error shape of `api.minecraftservices.com`. `login_with_xbox` answers
     * `{"path":"…","errorMessage":"Invalid identity token"}`; other endpoints use `error`.
     * Parsed best-effort: a missing or renamed field only costs the detail line.
     */
    @Serializable
    private data class McServiceError(
        @SerialName("errorMessage") val errorMessage: String? = null,
        val error: String? = null,
        val path: String? = null,
    ) {
        fun messageOrNull(): String? =
            errorMessage?.takeIf { it.isNotBlank() } ?: error?.takeIf { it.isNotBlank() }
    }

    @Serializable
    private data class EntitlementsResponse(
        val items: List<JsonElement> = emptyList(),
        val signature: String? = null,
        @SerialName("keyId") val keyId: String? = null,
    )

    companion object {

        /**
         * There is deliberately no fallback client id here. The id belongs to the launcher's own
         * Azure application, is stored in the launcher settings (`auth.microsoft.client_id`) or
         * comes from `LUMEN_MS_CLIENT_ID`, and signing in without one fails with an actionable
         * message instead of borrowing another product's registration.
         */
        private const val SCOPE = "XboxLive.signin offline_access"
        private const val GRANT_DEVICE_CODE = "urn:ietf:params:oauth:grant-type:device_code"

        private const val DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        private const val TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        private const val XBL_URL = "https://user.auth.xboxlive.com/user/authenticate"
        private const val XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
        private const val MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox"
        private const val PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"
        private const val ENTITLEMENTS_URL = "https://api.minecraftservices.com/entitlements/mcstore"
        private const val SKIN_UPLOAD_URL = "https://api.minecraftservices.com/minecraft/profile/skins"

        /** CredentialStore keys, namespaced so other subsystems cannot collide. */
        const val KEY_SESSION = "ms.session"
        const val KEY_REFRESH = "ms.refresh"
        const val KEY_UUID = "ms.uuid"
        const val KEY_NAME = "ms.name"

        private val log = com.lumen.launcher.util.Log.get("MicrosoftAuthService")
    }
}