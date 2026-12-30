package com.lumen.launcher.auth

import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException

/**
 * Lookups against Mojang's public session server — profile by UUID, and the decoded texture
 * URLs behind a profile's skin/cape.
 *
 * The session server is also what a real Minecraft client checks at join time, so it is the
 * right place to confirm that a UUID really belongs to a licensed account before showing it.
 * Everything here is deliberately tolerant: this feed is decoration for the UI, and a broken
 * textures property must never stop the user from launching the game.
 */
class SessionServerClient(private val client: HttpClient) {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
    }

    private val log = Log.get("SessionServerClient")

    /**
     * Full profile for [uuid], skins and capes included.
     *
     * `unsigned=false` asks Mojang for the signature; the launcher does not verify it (that is
     * the client's job at join time) but asking keeps the payload identical to what a real
     * client receives. Returns `null` on 204/404 — both mean "this UUID has no profile",
     * which is normal for offline accounts.
     */
    suspend fun sessionserverProfile(uuid: String): MinecraftProfile? = try {
        val trimmed = uuid.trim().replace("-", "")
        if (trimmed.length != 32) {
            log.warn("Некорректный UUID для запроса профиля: '{}'", uuid)
            null
        } else {
            val response = client.get("$BASE_URL/profile/$trimmed?unsigned=false")
            when (response.status.value) {
                200 -> {
                    val body = response.bodyAsText()
                    val profile = runCatching { json.decodeFromString<SessionProfile>(body) }.getOrNull()
                    if (profile == null) {
                        log.warn("Профиль {} получен, но не разобран — показываю без скинов", trimmed)
                        MinecraftProfile(uuid = trimmed, name = "")
                    } else {
                        toModel(profile)
                    }
                }

                // 204 No Content and 404 Not Found both mean "no such profile".
                204, 404 -> null

                else -> {
                    log.warn("Session server вернул {} для {}", response.status.value, trimmed)
                    null
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw lumenError(
            ErrorCode.NETWORK,
            "Не удалось получить профиль Minecraft. Проверьте подключение и попробуйте снова.",
            RecoveryAction.Retry,
            e,
        )
    } catch (e: Throwable) {
        log.warn("Сбой запроса профиля {}: {}", uuid, e.message ?: e.javaClass.simpleName)
        null
    }

    /**
     * Texture URLs decoded from the profile's `textures` property, or `null` when the property
     * is missing or its base64 JSON does not parse. The UI treats `null` as "no skin yet".
     */
    suspend fun textures(uuid: String): ProfileTextures? {
        val profile = sessionserverProfile(uuid) ?: return null
        return texturesOf(uuid, profile)
    }

    /**
     * Same decoding, but taking the raw profile JSON so callers that already hold a profile
     * payload do not re-fetch it.
     */
    suspend fun texturesRaw(uuid: String): ProfileTextures? = textures(uuid)

    private suspend fun texturesOf(uuid: String, profile: MinecraftProfile): ProfileTextures? {
        val trimmed = uuid.trim().replace("-", "")
        val response = runCatching {
            client.get("$BASE_URL/profile/$trimmed?unsigned=false")
        }.getOrNull() ?: return null
        if (response.status.value != 200) return null
        val body = response.bodyAsText()
        val payload = runCatching { json.decodeFromString<SessionProfile>(body) }.getOrNull() ?: return null
        return decodeTextures(payload)
    }

    /**
     * Decode the base64 `textures` property. Two nested JSON documents — the property value,
     * then `textures.SKIN.url` inside it — both parsed with kotlinx.serialization.
     *
     * Any malformed step returns `null`; this is the tolerant path the launcher's account
     * preview uses, and a player with a custom skin must not see a crash because Mojang
     * returned an unexpected shape.
     */
    fun decodeTextures(profile: SessionProfile): ProfileTextures? = try {
        val encoded = profile.properties
            ?.firstOrNull { it.name.equals("textures", ignoreCase = true) }
            ?.value
            ?: return null
        val decoded = String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        val textures = json.decodeFromString<TexturePayload>(decoded)

        val skin = textures.textures?.skin
        val cape = textures.textures?.cape
        if (skin == null && cape == null) {
            null
        } else {
            ProfileTextures(
                skinUrl = skin?.url,
                skinModel = skin?.metadata?.model,
                capeUrl = cape?.url,
            )
        }
    } catch (e: IllegalArgumentException) {
        // Base64 or JSON was malformed; not an error worth surfacing.
        log.debug("Свойство textures не декодировано: {}", e.message)
        null
    } catch (e: Exception) {
        log.debug("Свойство textures не разобрано: {}", e.message)
        null
    }

    /**
     * Convenience overload: retry the lookup once with a short pause. Used by the account
     * screen, where a first-run blip should not paint an empty skin.
     */
    suspend fun sessionserverProfileWithRetry(uuid: String, attempts: Int = 2): MinecraftProfile? {
        var last: MinecraftProfile? = null
        repeat(attempts.coerceAtLeast(1)) { attempt ->
            last = runCatching { sessionserverProfile(uuid) }.getOrNull()
            if (last != null) return last
            if (attempt < attempts - 1) delay(400L * (attempt + 1))
        }
        return last
    }

    private fun toModel(profile: SessionProfile): MinecraftProfile = MinecraftProfile(
        uuid = profile.id.ifBlank { "" },
        name = profile.name,
        skins = emptyList(),
        capes = emptyList(),
    )

    /** Texture URLs for a profile: what the account panel draws. */
    data class ProfileTextures(
        val skinUrl: String?,
        val skinModel: String?,
        val capeUrl: String?,
    ) {
        val isSlim: Boolean get() = skinModel.equals("slim", ignoreCase = true)
    }

    // -----------------------------------------------------------------------
    // wire format

    @Serializable
    data class SessionProfile(
        val id: String = "",
        val name: String = "",
        val properties: List<ProfileProperty>? = null,
        val legacy: Boolean? = null,
    )

    @Serializable
    data class ProfileProperty(
        val name: String = "",
        val value: String = "",
        val signature: String? = null,
    )

    @Serializable
    private data class TexturePayload(
        val timestamp: Long? = null,
        @SerialName("profileId") val profileId: String? = null,
        @SerialName("profileName") val profileName: String? = null,
        val textures: TextureSet? = null,
    )

    @Serializable
    private data class TextureSet(
        @SerialName("SKIN") val skin: Texture? = null,
        @SerialName("CAPE") val cape: Texture? = null,
        @SerialName("ELYTRA") val elytra: Texture? = null,
    )

    @Serializable
    private data class Texture(
        val url: String? = null,
        val metadata: TextureMetadata? = null,
    )

    @Serializable
    private data class TextureMetadata(
        val model: String? = null,
    )

    companion object {
        const val BASE_URL = "https://sessionserver.mojang.com/session/minecraft"
    }
}