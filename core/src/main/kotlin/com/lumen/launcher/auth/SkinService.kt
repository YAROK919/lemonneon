package com.lumen.launcher.auth

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.SafePaths
import com.lumen.launcher.util.UrlSafety
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import javax.imageio.ImageIO

/** Skin arm geometry supported by Minecraft. */
enum class SkinVariant(val apiValue: String) {
    CLASSIC("classic"),
    SLIM("slim"),
    ;

    companion object {
        fun fromApi(raw: String?): SkinVariant =
            if (raw.equals("slim", ignoreCase = true)) SLIM else CLASSIC
    }
}

/** Local validation outcome before storing or uploading a PNG skin. */
data class SkinValidation(
    val valid: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val error: String? = null,
)

/** Resolved remote skin/cape texture metadata from Mojang or Ely.by. */
data class RemoteSkinInfo(
    val skinUrl: String,
    val variant: SkinVariant = SkinVariant.CLASSIC,
    val capeUrl: String? = null,
)

/** Local cached or custom skin resolved under `%APPDATA%\Lumen\skins\`. */
data class StoredSkin(
    val skinPath: Path,
    val capePath: Path? = null,
    val variant: SkinVariant = SkinVariant.CLASSIC,
    val isLocalOverride: Boolean = false,
)

/**
 * Skin & cape management over Mojang/Microsoft Services, Ely.by fallback, and local offline PNGs.
 *
 * Tokens are sent only in the `Authorization` header and never logged. All persisted PNG textures
 * are written atomically (`*.part` + move) under `%APPDATA%\Lumen\skins`.
 */
class SkinService(
    private val client: HttpClient,
    private val cacheDir: Path = AppPaths.cache.resolve("skins"),
    private val skinsDir: Path = AppPaths.skins,
    private val allowLoopbackHttpForTests: Boolean = false,
) {

    private val log = Log.get("SkinService")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Serializable
    private data class ProfileDto(
        val id: String = "",
        val name: String = "",
        val skins: List<SkinEntry> = emptyList(),
        val capes: List<CapeEntry> = emptyList(),
    )

    /** Fetch the latest profile (active/inactive skins and capes) for a Microsoft account. */
    suspend fun fetchProfile(accessToken: String): MinecraftProfile {
        requireToken(accessToken)
        val response = client.get("$BASE_URL/minecraft/profile") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        requireSuccess(response.status.value, "Failed to load skin profile")
        return parseProfile(response.bodyAsText())
    }

    /** Upload a validated PNG skin file (`64x64` or `64x32`) with the chosen [variant]. */
    suspend fun uploadSkin(
        accessToken: String,
        pngBytes: ByteArray,
        variant: SkinVariant,
    ): MinecraftProfile {
        requireToken(accessToken)
        val check = validatePng(pngBytes, maxBytes = MAX_SKIN_BYTES)
        if (!check.valid) {
            throw lumenError(ErrorCode.INCOMPATIBLE, check.error ?: "Invalid skin PNG.")
        }
        val response = client.submitFormWithBinaryData(
            url = "$BASE_URL/minecraft/profile/skins",
            formData = formData {
                append("variant", variant.apiValue)
                append(
                    key = "file",
                    value = pngBytes,
                    headers = Headers.build {
                        append(HttpHeaders.ContentType, "image/png")
                        append(HttpHeaders.ContentDisposition, "filename=\"skin.png\"")
                    },
                )
            },
        ) {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        requireSuccess(response.status.value, "Failed to upload skin")
        return parseProfile(response.bodyAsText())
    }

    /** Equip one of the capes owned by the account. */
    suspend fun setActiveCape(accessToken: String, capeId: String): MinecraftProfile {
        requireToken(accessToken)
        val payload = buildJsonObject { put("capeId", capeId) }.toString()
        val response = client.put("$BASE_URL/minecraft/profile/capes/active") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        requireSuccess(response.status.value, "Failed to equip cape")
        return parseProfile(response.bodyAsText())
    }

    /** Hide the currently equipped cape. */
    suspend fun hideCape(accessToken: String): MinecraftProfile {
        requireToken(accessToken)
        val response = client.delete("$BASE_URL/minecraft/profile/capes/active") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        requireSuccess(response.status.value, "Failed to hide cape")
        return parseProfile(response.bodyAsText())
    }

    /** Reset the active skin back to Minecraft's default. */
    suspend fun resetSkin(accessToken: String): MinecraftProfile {
        requireToken(accessToken)
        val response = client.delete("$BASE_URL/minecraft/profile/skins/active") {
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        requireSuccess(response.status.value, "Failed to reset skin")
        return parseProfile(response.bodyAsText())
    }

    /**
     * Save a custom local PNG skin atomically under [skinsDir] for offline or preview use.
     *
     * Rejects invalid dimensions or non-PNG bytes before touching disk.
     */
    fun saveLocalSkin(
        accountKey: String,
        pngBytes: ByteArray,
        variant: SkinVariant = SkinVariant.CLASSIC,
    ): StoredSkin {
        val check = validatePng(pngBytes, maxBytes = MAX_LOCAL_SKIN_BYTES)
        if (!check.valid) {
            throw lumenError(ErrorCode.INCOMPATIBLE, check.error ?: "Invalid skin PNG.")
        }
        val safeKey = sanitizeKey(accountKey)
        val dir = Files2.ensureDir(skinsDir)
        val pngTarget = SafePaths.resolveLeafFile(dir, "$safeKey-custom.png")
        val metaTarget = SafePaths.resolveLeafFile(dir, "$safeKey-custom.meta")
        writeAtomically(pngTarget, pngBytes)
        writeAtomically(metaTarget, variant.apiValue.toByteArray(StandardCharsets.UTF_8))
        return StoredSkin(skinPath = pngTarget, capePath = null, variant = variant, isLocalOverride = true)
    }

    /** Load a previously saved custom local PNG skin for [accountKey], if valid. */
    fun loadLocalSkin(accountKey: String): StoredSkin? {
        val safeKey = sanitizeKey(accountKey)
        val pngFile = runCatching { SafePaths.resolveLeafFile(skinsDir, "$safeKey-custom.png") }.getOrNull() ?: return null
        if (!Files.isRegularFile(pngFile)) return null
        val size = runCatching { Files.size(pngFile) }.getOrDefault(-1L)
        if (size <= 0L || size > MAX_LOCAL_SKIN_BYTES) return null
        val bytes = runCatching { Files.readAllBytes(pngFile) }.getOrNull() ?: return null
        if (!validatePng(bytes, maxBytes = MAX_LOCAL_SKIN_BYTES).valid) return null
        val metaFile = runCatching { SafePaths.resolveLeafFile(skinsDir, "$safeKey-custom.meta") }.getOrNull()
        val variantRaw = runCatching {
            if (metaFile != null && Files.isRegularFile(metaFile) && Files.size(metaFile) <= 64L) {
                Files.readString(metaFile, StandardCharsets.UTF_8).trim()
            } else {
                null
            }
        }.getOrNull()
        return StoredSkin(
            skinPath = pngFile,
            capePath = null,
            variant = SkinVariant.fromApi(variantRaw),
            isLocalOverride = true,
        )
    }

    /** Delete any locally stored custom PNG override for [accountKey]. */
    fun clearLocalSkin(accountKey: String): Boolean {
        val safeKey = sanitizeKey(accountKey)
        val pngTarget = runCatching { SafePaths.resolveLeafFile(skinsDir, "$safeKey-custom.png") }.getOrNull() ?: return false
        val metaTarget = runCatching { SafePaths.resolveLeafFile(skinsDir, "$safeKey-custom.meta") }.getOrNull()
        val pngDeleted = runCatching { Files.deleteIfExists(pngTarget) }.getOrDefault(false)
        if (metaTarget != null) runCatching { Files.deleteIfExists(metaTarget) }
        return pngDeleted
    }

    /** Look up public Mojang session textures by UUID (dashed or undashed). */
    suspend fun fetchMojangTexturesByUuid(uuid: String): RemoteSkinInfo? {
        val clean = uuid.trim().replace("-", "").lowercase()
        if (clean.length != 32 || !clean.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return runCatching {
            val response = client.get("$MOJANG_SESSION_URL/session/minecraft/profile/$clean")
            if (response.status.value !in 200..299) return@runCatching null
            parseMojangSessionProfile(response.bodyAsText())
        }.onFailure {
            log.debug("Mojang session texture lookup failed for {}: {}", clean, it.message)
        }.getOrNull()
    }

    /** Look up Ely.by skin/cape textures by nickname when available. */
    suspend fun fetchElyByTextures(nickname: String): RemoteSkinInfo? {
        val trimmed = nickname.trim()
        if (trimmed.isEmpty()) return null
        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8)
        return runCatching {
            val response = client.get("$ELY_BY_TEXTURES_URL/$encoded")
            if (response.status.value != 200) return@runCatching null
            parseElyByTextures(response.bodyAsText())
        }.onFailure {
            log.debug("Ely.by texture lookup failed for {}: {}", trimmed, it.message)
        }.getOrNull()
    }

    /**
     * Resolve the best available skin for an account, caching downloaded textures atomically
     * under [skinsDir] so previews continue working offline.
     */
    suspend fun resolveAccountSkin(
        accountKey: String,
        uuid: String?,
        nickname: String?,
        isMicrosoft: Boolean,
        profile: MinecraftProfile? = null,
    ): StoredSkin? {
        val safeKey = sanitizeKey(accountKey)

        // Custom local PNG takes priority for offline accounts.
        if (!isMicrosoft) {
            loadLocalSkin(accountKey)?.let { return it }
        }

        // Official Microsoft/Mojang active profile texture.
        if (isMicrosoft && profile != null) {
            val activeSkin = profile.skins.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }
                ?: profile.skins.firstOrNull()
            val activeCape = profile.capes.firstOrNull { it.state.equals("ACTIVE", ignoreCase = true) }
            if (activeSkin?.url != null) {
                val skinFile = downloadTextureTo(activeSkin.url, skinsDir, "$safeKey-mojang")
                val capeFile = activeCape?.url?.let { downloadTextureTo(it, skinsDir, "$safeKey-cape") }
                if (skinFile != null) {
                    return StoredSkin(
                        skinPath = skinFile,
                        capePath = capeFile,
                        variant = SkinVariant.fromApi(activeSkin.variant),
                        isLocalOverride = false,
                    )
                }
            }
        }

        // Mojang sessionserver lookup by UUID for Microsoft profiles when profile skins aren't loaded yet.
        if (isMicrosoft && !uuid.isNullOrBlank()) {
            val remote = fetchMojangTexturesByUuid(uuid)
            if (remote != null) {
                val skinFile = downloadTextureTo(remote.skinUrl, skinsDir, "$safeKey-mojang")
                val capeFile = remote.capeUrl?.let { downloadTextureTo(it, skinsDir, "$safeKey-cape") }
                if (skinFile != null) {
                    return StoredSkin(
                        skinPath = skinFile,
                        capePath = capeFile,
                        variant = remote.variant,
                        isLocalOverride = false,
                    )
                }
            }
        }

        // Ely.by lookup fallback for offline nicknames (or when no local override exists).
        if (!nickname.isNullOrBlank() && !isMicrosoft) {
            val ely = fetchElyByTextures(nickname)
            if (ely != null) {
                val skinFile = downloadTextureTo(ely.skinUrl, skinsDir, "$safeKey-elyby")
                val capeFile = ely.capeUrl?.let { downloadTextureTo(it, skinsDir, "$safeKey-cape") }
                if (skinFile != null) {
                    return StoredSkin(
                        skinPath = skinFile,
                        capePath = capeFile,
                        variant = ely.variant,
                        isLocalOverride = false,
                    )
                }
            }
        }

        // Offline fallback to previously cached skin PNG.
        val cachedMojang = skinsDir.resolve("$safeKey-mojang.png")
        if (isMicrosoft && Files.isRegularFile(cachedMojang)) {
            val cachedCape = skinsDir.resolve("$safeKey-cape.png").takeIf { Files.isRegularFile(it) }
            return StoredSkin(skinPath = cachedMojang, capePath = cachedCape)
        }
        val cachedEly = skinsDir.resolve("$safeKey-elyby.png")
        if (Files.isRegularFile(cachedEly)) {
            val cachedCape = skinsDir.resolve("$safeKey-cape.png").takeIf { Files.isRegularFile(it) }
            return StoredSkin(skinPath = cachedEly, capePath = cachedCape)
        }
        return loadLocalSkin(accountKey)
    }

    /**
     * Download a skin or cape PNG into [cacheDir] atomically and return its local path.
     *
     * Returns `null` on failure so a transient texture CDN hiccup never breaks the settings screen.
     */
    suspend fun downloadTexture(url: String, cacheKey: String): Path? =
        downloadTextureTo(url, cacheDir, cacheKey)

    private suspend fun downloadTextureTo(url: String, directory: Path, cacheKey: String): Path? {
        val rawTrimmed = url.trim()
        // Mojang's legacy session payloads sometimes advertise http://textures.minecraft.net;
        // upgrade that trusted host to HTTPS before applying strict transport validation.
        val normalizedUrl = if (rawTrimmed.startsWith("http://textures.minecraft.net/", ignoreCase = true)) {
            "https://" + rawTrimmed.removePrefix("http://").removePrefix("HTTP://")
        } else {
            rawTrimmed
        }
        if (!UrlSafety.isTrustedSkinUrl(normalizedUrl, allowLoopbackHttp = allowLoopbackHttpForTests)) {
            log.warn("Rejected untrusted or insecure skin texture URL.")
            return null
        }
        val safeKey = sanitizeKey(cacheKey)
        val target = SafePaths.resolveLeafFile(Files2.ensureDir(directory), "$safeKey.png")
        return runCatching {
            val response = client.get(normalizedUrl)
            val finalUrl = response.call.request.url.toString()
            if (!UrlSafety.isTrustedSkinUrl(finalUrl, allowLoopbackHttp = allowLoopbackHttpForTests)) {
                log.warn("Rejected skin texture redirect to untrusted host.")
                return@runCatching null
            }
            if (response.status.value !in 200..299) return@runCatching null
            val bytes = readBoundedBytes(response.bodyAsChannel(), MAX_REMOTE_TEXTURE_BYTES) ?: return@runCatching null
            if (bytes.isEmpty() || !hasPngMagic(bytes)) return@runCatching null
            writeAtomically(target, bytes)
            target
        }.onFailure {
            log.debug("Failed to download texture {}: {}", safeKey, it.message)
        }.getOrNull()
    }

    private suspend fun readBoundedBytes(channel: io.ktor.utils.io.ByteReadChannel, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val read = channel.readAvailable(buf, 0, buf.size)
            if (read < 0) break
            if (read == 0) continue
            if (out.size() + read > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun writeAtomically(target: Path, bytes: ByteArray) {
        Files2.ensureParent(target)
        val part = Files2.partFile(target)
        try {
            Files.write(part, bytes)
            Files2.atomicMove(part, target)
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            throw t
        }
    }

    internal fun parseProfile(body: String): MinecraftProfile {
        val dto = json.decodeFromString(ProfileDto.serializer(), body)
        return MinecraftProfile(
            uuid = dto.id,
            name = dto.name,
            skins = dto.skins,
            capes = dto.capes,
        )
    }

    internal fun parseMojangSessionProfile(body: String): RemoteSkinInfo? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val properties = root["properties"]?.jsonArray ?: return@runCatching null
        val encoded = properties
            .map { it.jsonObject }
            .firstOrNull { it["name"]?.jsonPrimitive?.content == "textures" }
            ?.get("value")?.jsonPrimitive?.content
            ?: return@runCatching null
        val decoded = String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)
        val textures = json.parseToJsonElement(decoded).jsonObject["textures"]?.jsonObject
            ?: return@runCatching null
        val skinObj = textures["SKIN"]?.jsonObject ?: return@runCatching null
        val skinUrl = skinObj["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: return@runCatching null
        val model = skinObj["metadata"]?.jsonObject?.get("model")?.jsonPrimitive?.content
        val capeUrl = textures["CAPE"]?.jsonObject?.get("url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        RemoteSkinInfo(skinUrl = skinUrl, variant = SkinVariant.fromApi(model), capeUrl = capeUrl)
    }.getOrNull()

    internal fun parseElyByTextures(body: String): RemoteSkinInfo? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val skinObj = root["SKIN"]?.jsonObject ?: return@runCatching null
        val skinUrl = skinObj["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: return@runCatching null
        val model = skinObj["metadata"]?.jsonObject?.get("model")?.jsonPrimitive?.content
        val capeUrl = root["CAPE"]?.jsonObject?.get("url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        RemoteSkinInfo(skinUrl = skinUrl, variant = SkinVariant.fromApi(model), capeUrl = capeUrl)
    }.getOrNull()

    private fun requireToken(accessToken: String) {
        if (accessToken.isBlank() || accessToken == "0") {
            throw lumenError(
                ErrorCode.AUTH,
                "Mojang skin upload requires a Microsoft account session.",
                RecoveryAction.ReopenSettings,
            )
        }
    }

    private fun requireSuccess(status: Int, prefix: String) {
        when (status) {
            in 200..299 -> return
            401 -> throw lumenError(
                ErrorCode.AUTH,
                "$prefix: session expired. Sign in with Microsoft again.",
                RecoveryAction.Reauthenticate,
            )
            429 -> throw lumenError(
                ErrorCode.NETWORK,
                "$prefix: rate limited by Mojang. Please try again in a minute.",
                RecoveryAction.Retry,
            )
            else -> throw lumenError(
                ErrorCode.NETWORK,
                "$prefix (HTTP $status).",
                RecoveryAction.Retry,
            )
        }
    }

    companion object {
        const val BASE_URL = "https://api.minecraftservices.com"
        const val MOJANG_SESSION_URL = "https://sessionserver.mojang.com"
        const val ELY_BY_TEXTURES_URL = "https://skinsystem.ely.by/textures"

        /** Mojang's maximum accepted skin file size (24 KB). */
        const val MAX_SKIN_BYTES = 24 * 1024

        /** Local offline PNG ceiling (64 KB) allowing uncompressed 64x64 skins. */
        const val MAX_LOCAL_SKIN_BYTES = 64 * 1024

        /** Maximum bytes accepted for a remote skin/cape texture download (256 KB). */
        const val MAX_REMOTE_TEXTURE_BYTES = 256 * 1024

        private val PNG_MAGIC = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )

        fun hasPngMagic(bytes: ByteArray): Boolean =
            bytes.size >= PNG_MAGIC.size && PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }

        fun sanitizeKey(raw: String): String {
            val cleaned = raw.trim()
                .lowercase()
                .replace(Regex("[^a-z0-9_-]"), "_")
                .trim('_')
                .take(80)
                .ifBlank { "skin" }
            return if (SafePaths.isWindowsReservedName(cleaned)) "skin_$cleaned" else cleaned
        }

        /**
         * Validate a PNG skin locally: PNG signature, size ceiling, and exact Minecraft
         * dimensions (`64x64` or legacy `64x32`).
         */
        fun validatePng(bytes: ByteArray, maxBytes: Int = MAX_SKIN_BYTES): SkinValidation {
            if (bytes.isEmpty()) {
                return SkinValidation(false, error = "Skin file is empty.")
            }
            if (bytes.size > maxBytes) {
                return SkinValidation(
                    false,
                    error = "Skin file is too large (${bytes.size / 1024} KB). Max allowed is ${maxBytes / 1024} KB.",
                )
            }
            if (!hasPngMagic(bytes)) {
                return SkinValidation(false, error = "Expected a PNG image file.")
            }
            val image = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
                ?: return SkinValidation(false, error = "Could not decode PNG image.")
            val w = image.width
            val h = image.height
            val validSize = (w == 64 && h == 64) || (w == 64 && h == 32)
            if (!validSize) {
                return SkinValidation(
                    false,
                    width = w,
                    height = h,
                    error = "Unsupported skin size (${w}x${h}). Expected 64x64 or 64x32.",
                )
            }
            return SkinValidation(true, width = w, height = h)
        }
    }
}
