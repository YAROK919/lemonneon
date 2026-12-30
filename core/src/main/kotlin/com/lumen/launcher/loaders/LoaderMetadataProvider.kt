package com.lumen.launcher.loaders

import com.lumen.launcher.mods.LoaderKind
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.get
import io.ktor.client.request.header
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Resolves the loader build list for a game version.
 *
 * Every loader family publishes its own feed, so the providers stay small and independent:
 * Fabric and Quilt expose JSON APIs, NeoForge publishes Maven metadata XML, and Forge
 * publishes a promotions JSON mapping each Minecraft version to its recommended build.
 */
interface LoaderMetadataProvider {

    val kind: LoaderKind

    /** All known loader builds for [gameVersion], newest first. */
    suspend fun versions(gameVersion: String): List<LoaderVersion>
}

/**
 * Fetches a text resource over HTTPS with bounded retries and a typed network error.
 *
 * Kept as one function so every provider shares the same security posture: **non-HTTPS
 * URLs are refused outright**, because a loader feed is trusted code input — it decides
 * which jars end up on the classpath.
 */
internal suspend fun fetchLoaderText(
    client: HttpClient,
    url: String,
    label: String,
): String {
    requireHttps(url)
    var lastError: Throwable? = null
    repeat(3) { attempt ->
        try {
            val response = client.get(url) {
                header("User-Agent", "LumenLauncher/1.0")
            }
            val status = response.status.value
            if (status in 200..299) return response.bodyAsText()
            lastError = lumenError(
                ErrorCode.NETWORK,
                "Сервер вернул код $status при запросе $label.",
                RecoveryAction.Retry,
            )
        } catch (t: Throwable) {
            lastError = t
        }
        if (attempt < 2) delay(800L * (attempt + 1))
    }
    throw lastError ?: lumenError(ErrorCode.NETWORK, "Не удалось получить $label.", RecoveryAction.Retry)
}

internal fun requireHttps(url: String) {
    if (!url.startsWith("https://")) {
        throw lumenError(
            ErrorCode.PLATFORM,
            "Загрузчик запрашивает небезопасный адрес. Соединение отклонено.",
        )
    }
}

internal object LoaderWire {
    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }
}

// ---------------------------------------------------------------------------
// Fabric
// ---------------------------------------------------------------------------

/**
 * `https://meta.fabricmc.net/v2/versions/loader/<gameVersion>` returns an array of
 * `{"loader": {"version": ..., "stable": ..., "maven": ...}, "intermediary": {...}}`.
 */
class FabricMetadataProvider(private val client: HttpClient) : LoaderMetadataProvider {

    override val kind = LoaderKind.FABRIC

    override suspend fun versions(gameVersion: String): List<LoaderVersion> {
        val body = fetchLoaderText(
            client,
            "https://meta.fabricmc.net/v2/versions/loader/$gameVersion",
            "список версий Fabric",
        )
        val array = LoaderWire.json.parseToJsonElement(body).jsonArray
        return array.mapNotNull { element ->
            val loader = element.jsonObject["loader"]?.jsonObject ?: return@mapNotNull null
            val version = loader["version"]?.jsonPrimitive?.content ?: return@mapNotNull null
            LoaderVersion(
                kind = kind,
                loaderVersion = version,
                gameVersion = gameVersion,
                stable = loader["stable"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true,
                maven = loader["maven"]?.jsonPrimitive?.content,
            )
        }
    }

    /** The loader's ready-made `inheritsFrom` version JSON. */
    fun profileJsonUrl(build: LoaderVersion): String =
        "https://meta.fabricmc.net/v2/versions/loader/" +
            "${build.gameVersion}/${build.loaderVersion}/profile/json"
}

// ---------------------------------------------------------------------------
// Quilt
// ---------------------------------------------------------------------------

/** Quilt mirrors Fabric's response shape. */
class QuiltMetadataProvider(private val client: HttpClient) : LoaderMetadataProvider {

    override val kind = LoaderKind.QUILT

    override suspend fun versions(gameVersion: String): List<LoaderVersion> {
        val body = fetchLoaderText(
            client,
            "https://meta.quiltmc.org/v3/versions/loader/$gameVersion",
            "список версий Quilt",
        )
        val array = LoaderWire.json.parseToJsonElement(body).jsonArray
        return array.mapNotNull { element ->
            val loader = element.jsonObject["loader"]?.jsonObject ?: return@mapNotNull null
            val version = loader["version"]?.jsonPrimitive?.content ?: return@mapNotNull null
            LoaderVersion(
                kind = kind,
                loaderVersion = version,
                gameVersion = gameVersion,
                stable = true,
                maven = loader["maven"]?.jsonPrimitive?.content,
            )
        }
    }

    fun profileJsonUrl(build: LoaderVersion): String =
        "https://meta.quiltmc.org/v3/versions/loader/" +
            "${build.gameVersion}/${build.loaderVersion}/profile/json"
}

// ---------------------------------------------------------------------------
// NeoForge
// ---------------------------------------------------------------------------

/**
 * NeoForge publishes `maven-metadata.xml`. The document carries no JSON and the project
 * forbids regex-based parsing of *JSON*, so the version list is read from the `<versions>`
 * block by a dedicated attribute-free scan; every extracted string is validated before use.
 */
class NeoForgeMetadataProvider(private val client: HttpClient) : LoaderMetadataProvider {

    override val kind = LoaderKind.NEOFORGE

    override suspend fun versions(gameVersion: String): List<LoaderVersion> {
        val body = fetchLoaderText(
            client,
            "https://maven.neoforged.net/net/neoforged/neoforge/maven-metadata.xml",
            "список версий NeoForge",
        )
        return extractVersions(body)
            .filter { matchesGameVersion(it, gameVersion) }
            .asReversed()
            .map { raw ->
                LoaderVersion(
                    kind = kind,
                    loaderVersion = raw,
                    gameVersion = gameVersion,
                    stable = true,
                    maven = "net.neoforged:neoforge:$raw",
                )
            }
    }

    /** Every `<version>` value inside `<versions>…</versions>`. */
    internal fun extractVersions(xml: String): List<String> {
        val start = xml.indexOf("<versions>")
        val end = xml.indexOf("</versions>")
        if (start < 0 || end <= start) return emptyList()
        val block = xml.substring(start + "<versions>".length, end)
        val result = mutableListOf<String>()
        var cursor = 0
        while (true) {
            val open = block.indexOf("<version>", cursor)
            if (open < 0) break
            val close = block.indexOf("</version>", open)
            if (close < 0) break
            val value = block.substring(open + "<version>".length, close).trim()
            if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '+' }) {
                result += value
            }
            cursor = close + "</version>".length
        }
        return result
    }

    /** `21.1.80` belongs to `1.21`; `1.20.1-47.1.79` belongs to `1.20.1`. */
    internal fun matchesGameVersion(loaderVersion: String, gameVersion: String): Boolean {
        val stripped = gameVersion.removePrefix("1.")
        val prefix = loaderVersion.substringBefore('-')
        return prefix == stripped || prefix == gameVersion || loaderVersion.startsWith("$gameVersion-")
    }
}

// ---------------------------------------------------------------------------
// Forge
// ---------------------------------------------------------------------------

/**
 * `promotions_slim.json` maps `<mcversion>-recommended` / `-latest` to build numbers.
 * Only promoted builds are offered, which matches what the official installer suggests.
 */
class ForgeMetadataProvider(private val client: HttpClient) : LoaderMetadataProvider {

    override val kind = LoaderKind.FORGE

    override suspend fun versions(gameVersion: String): List<LoaderVersion> {
        val body = fetchLoaderText(
            client,
            "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json",
            "список версий Forge",
        )
        val promos = LoaderWire.json.parseToJsonElement(body).jsonObject["promos"]?.jsonObject
            ?: return emptyList()
        val result = mutableListOf<LoaderVersion>()
        for (suffix in listOf("recommended", "latest")) {
            val build = promos["$gameVersion-$suffix"]?.jsonPrimitive?.content
                ?.takeIf { it.isNotBlank() } ?: continue
            if (result.any { it.loaderVersion == build }) continue
            result += LoaderVersion(
                kind = kind,
                loaderVersion = build,
                gameVersion = gameVersion,
                stable = suffix == "recommended",
                maven = "net.minecraftforge:forge:$gameVersion-$build",
            )
        }
        return result
    }
}