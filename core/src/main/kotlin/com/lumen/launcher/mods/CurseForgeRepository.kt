package com.lumen.launcher.mods

import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.delay
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.nio.file.Paths

/**
 * CurseForge v1 HTTP client (https://api.curseforge.com/v1).
 *
 * Every endpoint needs the `x-api-key` header. The key is **not** bundled with the build: it is
 * issued to one application and must not live in the repository. The launcher takes it from its
 * settings row or the environment ([curseForgeApiKey]); with no key the repository refuses every
 * call with a message naming both places to set it, instead of querying with a blank header and
 * showing an empty catalogue.
 */
class CurseForgeRepository(
    private val client: HttpClient,
    private val apiKey: String? = curseForgeApiKey(),
    private val modsDir: Path = Paths.get("mods"),
    private val baseUrl: String = BASE,
) : ModRepository {

    private val log = Log.get("CurseForgeRepository")

    /** True when a non-blank API key is available for CurseForge requests. */
    val isConfigured: Boolean
        get() = !apiKey?.trim().isNullOrEmpty()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Serializable
    private data class SearchResponse(
        val data: List<ModDto> = emptyList(),
        val pagination: Pagination? = null,
    )

    @Serializable
    private data class Pagination(
        @SerialName("totalCount") val totalCount: Long = 0,
        @SerialName("index") val index: Int = 0,
        @SerialName("pageSize") val pageSize: Int = 0,
    )

    @Serializable
    private data class ModDto(
        val id: Int = 0,
        val slug: String = "",
        val name: String = "",
        val summary: String = "",
        val classId: Int = CLASS_MODS,
        val authors: List<AuthorDto> = emptyList(),
        val logo: LogoDto? = null,
        @SerialName("downloadCount") val downloadCount: Long = 0,
        val categories: List<CategoryDto> = emptyList(),
        val links: LinksDto? = null,
        /**
         * `false` — автор запретил скачивание через сторонние приложения. `null` — CurseForge
         * не сообщил (старые записи); это не разрешение, поэтому поле не трактуется как `true`.
         */
        @SerialName("allowModDistribution") val allowModDistribution: Boolean? = null,
    )

    @Serializable
    private data class AuthorDto(val name: String = "")

    @Serializable
    private data class LogoDto(
        val url: String? = null,
        @SerialName("thumbnailUrl") val thumbnailUrl: String? = null,
    )

    @Serializable
    private data class CategoryDto(val name: String = "", val slug: String = "")

    @Serializable
    private data class LinksDto(val websiteUrl: String? = null)

    @Serializable
    private data class DataResponse<T>(val data: T? = null)

    @Serializable
    private data class ModFileDto(
        val id: Int = 0,
        @SerialName("displayName") val displayName: String = "",
        @SerialName("fileName") val fileName: String = "",
        @SerialName("downloadUrl") val downloadUrl: String = "",
        @SerialName("fileLength") val fileLength: Long = 0,
        val hashes: List<FileHashDto> = emptyList(),
        @SerialName("gameVersions") val gameVersions: List<String> = emptyList(),
        val loaders: List<String> = emptyList(),
        @SerialName("releaseType") val releaseType: Int = 1,
        val dependencies: List<FileDependencyDto> = emptyList(),
    )

    @Serializable
    private data class FileHashDto(val value: String = "", val algo: Int = 0)

    @Serializable
    private data class FileDependencyDto(
        @SerialName("modId") val modId: Int = 0,
        @SerialName("relationType") val relationType: Int? = null,
        val type: Int = 1,
    )

    /**
     * The key every request carries.
     *
     * A missing key is a configuration state, not a transport failure, so it is reported before
     * any request with the two places that can supply it. A blank key in the header would be
     * rejected by CurseForge as unauthenticated — the same failure with a worse message.
     */
    private fun requireKey(): String = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw lumenError(
            ErrorCode.AUTH,
            "Ключ CurseForge API не задан. Вставьте его в Настройках → Сеть или задайте " +
                "переменную окружения LUMEN_CF_API_KEY (либо CURSEFORGE_API_KEY) и перезапустите " +
                "лаунчер. Без ключа каталог CurseForge недоступен; Modrinth работает всегда.",
            RecoveryAction.ReopenSettings,
        )

    /**
     * Search one content class.
     *
     * The loader filter is only sent for mods. Shaders (class 6552) and resource packs (class 12)
     * are not indexed by mod loader on CurseForge either, so adding `modLoaderType` to their query
     * narrows the result set to nothing and the shader tab comes back empty.
     */
    override suspend fun search(
        query: String,
        gameVersion: String?,
        loader: LoaderKind?,
        type: ModProjectType,
        offset: Int,
        limit: Int,
    ): CatalogPageResult {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 50)
        val params = buildList {
            add("gameId" to "432")
            add("classId" to type.classId().toString())
            add("searchFilter" to query)
            if (!gameVersion.isNullOrBlank()) add("gameVersion" to gameVersion)
            if (loader != null && type == ModProjectType.MOD) {
                add("modLoaderType" to loader.curseForgeLoaderType().toString())
            }
            add("index" to safeOffset.toString())
            add("pageSize" to safeLimit.toString())
        }
        val response = request("/mods/search", params)
        val dto = decode(response, SearchResponse.serializer())
        return CatalogPagination.page(
            items = dto?.data?.map { it.toProject() }.orEmpty(),
            offset = dto?.pagination?.index ?: safeOffset,
            pageSize = dto?.pagination?.pageSize ?: safeLimit,
            totalCount = dto?.pagination?.totalCount?.toInt(),
        )
    }

    override suspend fun project(idOrSlug: String): ModProject? {
        val id = idOrSlug.toIntOrNull() ?: searchByIdOrSlug(idOrSlug) ?: return null
        val response = request("/mods/$id", emptyList())
        return decode(response, DataResponseSerializer(ModDto.serializer()))?.toProject()
    }

    /**
     * Найти проект по fingerprint'у локального jar.
     *
     * Эндпоинт CurseForge `/fingerprints` отвечает списком проектов ровно в том порядке, в
     * котором были переданы отпечатки, поэтому ответ сопоставляется с запросом по индексу —
     * единственный способ не перепутать, чей это файл. Возвращает `null`, когда CurseForge
     * файла не знает: молчаливой подстановки «первого проекта» здесь быть не должно.
     */
    override suspend fun fingerprintProject(fingerprint: Long): ModProject? {
        val response = request(
            "/fingerprints",
            emptyList(),
            body = fingerprintBody(fingerprint),
        )
        return decode(response, FingerprintResponseSerializer)?.firstOrNull()?.toProject()
    }

    /** Match a batch of local MurmurHash2 fingerprints against CurseForge's `/fingerprints` endpoint. */
    suspend fun matchFingerprints(fingerprints: List<Long>): Map<Long, CurseForgeFingerprintMatch> {
        val unique = fingerprints.filter { it != 0L }.distinct()
        if (unique.isEmpty() || !isConfigured) return emptyMap()
        val body = buildJsonObject {
            put(
                "fingerprints",
                JsonArray(unique.map { kotlinx.serialization.json.JsonPrimitive(it) }),
            )
        }.toString()
        val response = request("/fingerprints", emptyList(), body = body)
        if (response.isBlank()) return emptyMap()
        val root = runCatching { json.parseToJsonElement(response) as? JsonObject }.getOrNull() ?: return emptyMap()
        val data = root["data"] as? JsonObject ?: return emptyMap()
        val exactMatches = data["exactMatches"] as? JsonArray ?: return emptyMap()
        val result = LinkedHashMap<Long, CurseForgeFingerprintMatch>()
        for (item in exactMatches) {
            val matchObj = item as? JsonObject ?: continue
            val modId = matchObj["id"]?.jsonPrimitive?.intOrNull ?: continue
            val fileObj = matchObj["file"] as? JsonObject ?: continue
            val fileId = fileObj["id"]?.jsonPrimitive?.intOrNull ?: continue
            val fileFingerprint = fileObj["fileFingerprint"]?.jsonPrimitive?.longOrNull ?: continue
            val sha1 = (fileObj["hashes"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it["algo"]?.jsonPrimitive?.intOrNull == 1 }
                ?.get("value")
                ?.jsonPrimitive
                ?.content
            result[fileFingerprint] = CurseForgeFingerprintMatch(
                projectId = modId.toString(),
                fileId = fileId.toString(),
                sha1 = sha1,
            )
        }
        return result
    }

    override suspend fun versions(
        projectId: String,
        gameVersion: String?,
        loader: LoaderKind?,
    ): List<ModVersion> {
        val id = projectId.toIntOrNull() ?: searchByIdOrSlug(projectId) ?: return emptyList()
        val params = buildList {
            if (!gameVersion.isNullOrBlank()) add("gameVersion" to gameVersion)
            if (loader != null) add("modLoaderType" to loader.curseForgeLoaderType().toString())
            add("pageSize" to "50")
        }
        val response = request("/mods/$id/files", params)
        val files = decode(response, ModFileListSerializer)
            ?: return emptyList()
        val versions = files.map { file -> file.toVersion(id.toString()) }
        if (versions.none { it.downloadUrl.isBlank() }) return versions

        // A missing direct link means the author forbade third-party distribution
        // (`allowModDistribution = false`) or the file was pulled. The project call is made only
        // on this path, so the normal catalogue flow does not pay for it.
        val project = decode(
            request("/mods/$id", emptyList()),
            DataResponseSerializer(ModDto.serializer()),
        )
        val webUrl = project?.links?.websiteUrl ?: curseForgeWebUrl(project, id)
        val allowed = project?.allowModDistribution
        return versions.map { version ->
            version.copy(
                // Defence in depth: if the API ever returns a link for a project that forbids
                // distribution, installing it is still not allowed.
                downloadUrl = if (allowed == false) "" else version.downloadUrl,
                webUrl = version.webUrl ?: webUrl,
            )
        }
    }

    /** Project page used when the API sends no `links.websiteUrl`. */
    private fun curseForgeWebUrl(project: ModDto?, id: Int): String {
        val segment = when (project?.classId) {
            12 -> "texture-packs"
            6552 -> "shaders"
            else -> "mc-mods"
        }
        val slug = project?.slug?.takeIf { it.isNotBlank() } ?: id.toString()
        return "https://www.curseforge.com/minecraft/$segment/$slug"
    }

    override suspend fun resolveDownload(version: ModVersion): DownloadRequest {
        if (version.downloadUrl.isBlank()) {
            val link = version.webUrl?.let { " Страница проекта: $it" }.orEmpty()
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "У версии ${version.versionNumber} нет разрешённой прямой ссылки: автор запретил " +
                    "скачивание через лаунчеры (allowModDistribution) или файл снят с публикации." +
                    link,
                RecoveryAction.Retry,
            )
        }
        return DownloadRequest(
            url = version.downloadUrl,
            target = ModFileName.resolveIn(modsDir, version.fileName),
            sha1 = version.sha1,
            size = version.fileSize.takeIf { it > 0 },
            label = version.fileName,
        )
    }

    /** Resolve a slug to a numeric project id via the search endpoint. */
    private suspend fun searchByIdOrSlug(slugOrId: String): Int? {
        val response = request(
            "/mods/search",
            listOf(
                "gameId" to "432",
                "searchFilter" to slugOrId,
                "pageSize" to "10",
            ),
        )
        val hits = decode(response, SearchResponse.serializer())?.data.orEmpty()
        return hits.firstOrNull { it.slug.equals(slugOrId, ignoreCase = true) }?.id
            ?: hits.firstOrNull()?.id
    }

    private suspend fun request(path: String, params: List<Pair<String, String>>): String =
        request(path, params, body = null)

    /**
     * One CurseForge call. A non-null [body] switches the verb to POST — the `/fingerprints`
     * endpoint is the only one that takes one, and it expects `{ "fingerprints": [...] }`.
     */
    private suspend fun request(
        path: String,
        params: List<Pair<String, String>>,
        body: String?,
    ): String {
        val key = requireKey()
        var attempt = 0
        while (true) {
            attempt++
            val response = if (body == null) {
                client.get("$baseUrl$path") {
                    header("x-api-key", key)
                    params.forEach { (name, value) -> parameter(name, value) }
                }
            } else {
                client.post("$baseUrl$path") {
                    header("x-api-key", key)
                    contentType(ContentType.Application.Json)
                    setBody(body)
                    params.forEach { (name, value) -> parameter(name, value) }
                }
            }
            when (response.status.value) {
                401, 403 -> throw lumenError(
                    ErrorCode.AUTH,
                    "Ключ CurseForge отозван или недействителен; задайте свой в настройках или " +
                        "через LUMEN_CF_API_KEY. Modrinth продолжает работать без ключа.",
                    // A retry with the same key cannot help: the only recovery is to supply a
                    // different one, so the banner action must lead straight to the settings.
                    RecoveryAction.ReopenSettings,
                )

                404 -> return ""

                // CurseForge разрешает ~1000 запросов в минуту на ключ; превышение приходит
                // как 429 с `Retry-After` в секундах. Один повтор после паузы — и честная
                // ошибка, если лимит не отпустил: молчаливый пустой список был бы хуже.
                429 -> {
                    if (attempt < MAX_ATTEMPTS) {
                        val waitMs = retryAfterMillis(response)
                        log.warn("CurseForge ограничил частоту (429). Повтор через {} мс.", waitMs)
                        delay(waitMs)
                        continue
                    }
                    throw lumenError(
                        ErrorCode.NETWORK,
                        "CurseForge ограничил частоту запросов (HTTP 429) даже после паузы. " +
                            "Подождите минуту и повторите.",
                        RecoveryAction.Retry,
                    )
                }

                else -> {
                    if (!response.status.isSuccess()) {
                        throw lumenError(
                            ErrorCode.NETWORK,
                            "CurseForge вернул ${response.status.value}. Попробуйте позже.",
                            RecoveryAction.Retry,
                        )
                    }
                    return response.bodyAsText()
                }
            }
        }
    }

    /**
     * `Retry-After` is either a number of seconds or an HTTP date. CurseForge sends the seconds
     * form; anything unparsable falls back to two seconds, and the wait is capped so a hostile
     * header cannot stall the UI.
     */
    private fun retryAfterMillis(response: HttpResponse): Long {
        val seconds = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()
        return ((seconds ?: DEFAULT_RETRY_AFTER_SECONDS) * 1_000L)
            .coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)
    }

    private fun <T> decode(body: String, serializer: KSerializer<T>): T? {
        if (body.isBlank()) return null
        return runCatching { json.decodeFromString(serializer, body) }.getOrElse {
            log.warn("CurseForge JSON не распознан: ${it.message}")
            null
        }
    }

    private fun ModDto.toProject(): ModProject = ModProject(
        id = id.toString(),
        source = ModSource.CURSEFORGE,
        slug = slug,
        title = name,
        description = summary,
        author = authors.firstOrNull()?.name.orEmpty(),
        iconUrl = logo?.url ?: logo?.thumbnailUrl,
        downloads = downloadCount,
        categories = categories.map { it.name },
        projectType = when (classId) {
            12 -> ModProjectType.RESOURCEPACK
            6552 -> ModProjectType.SHADER
            6945 -> ModProjectType.DATAPACK
            else -> ModProjectType.MOD
        },
    )

    /** CurseForge FileRelationType: 1 embedded, 2 optional, 3 required, 5 incompatible, 6 include. */
    /**
     * CurseForge `FileRelationType` enum:
     * 1 = EmbeddedLibrary, 2 = OptionalDependency, 3 = RequiredDependency,
     * 4 = Tool, 5 = Incompatible, 6 = Include.
     */
    private fun FileDependencyDto.toDependency(): ModDependency = ModDependency(
        projectId = modId.takeIf { it != 0 }?.toString(),
        source = ModSource.CURSEFORGE,
        versionId = null,
        dependencyType = when (relationType ?: type) {
            3 -> "required"
            2 -> "optional"
            5 -> "incompatible"
            1, 6 -> "embedded"
            else -> "optional"
        },
    )

    private fun ModFileDto.toVersion(projectId: String): ModVersion {
        val rawLoaders = loaders.map { it.lowercase() }
        val inferredLoaders = if (rawLoaders.isNotEmpty()) {
            rawLoaders.mapNotNull { LoaderKind.fromApiToken(it) }
        } else {
            gameVersions.mapNotNull { LoaderKind.fromApiToken(it) }
        }
        val fileNameToUse = fileName.ifBlank { displayName.ifBlank { "mod.jar" } }
        return ModVersion(
            id = id.toString(),
            projectId = projectId,
            source = ModSource.CURSEFORGE,
            versionNumber = displayName.ifBlank { fileNameToUse },
            gameVersions = gameVersions,
            // A missing loader list means the file works on every loader.
            loaders = inferredLoaders.ifEmpty { LoaderKind.entries.toList() },
            downloadUrl = downloadUrl,
            fileName = fileNameToUse,
            sha1 = hashes.firstOrNull { it.algo == 1 }?.value,
            fileSize = fileLength,
            dependencies = dependencies.map { it.toDependency() },
            releaseChannel = when (releaseType) {
                2 -> "beta"
                3 -> "alpha"
                else -> "release"
            },
        )
    }

    /** Тело запроса `/fingerprints`: CurseForge ждёт список отпечатков, не одну пару. */
    private fun fingerprintBody(fingerprint: Long): String =
        buildJsonObject { put("fingerprints", kotlinx.serialization.json.JsonArray(listOf(
            kotlinx.serialization.json.JsonPrimitive(fingerprint),
        ))) }.toString()

    private companion object {
        const val BASE = "https://api.curseforge.com/v1"
        const val CLASS_MODS = 6

        /** First try plus one retry after a 429. */
        const val MAX_ATTEMPTS = 2
        const val DEFAULT_RETRY_AFTER_SECONDS = 2L
        const val MIN_RETRY_AFTER_MS = 500L
        const val MAX_RETRY_AFTER_MS = 10_000L

        /**
         * `/fingerprints` отвечает `{ "data": [ { ...mod... } ] }`. Порядок совпадает с
         * запросом, поэтому первый элемент — проект переданного отпечатка.
         */
        val FingerprintResponseSerializer: KSerializer<List<ModDto>> =
            DataResponseSerializer(kotlinx.serialization.builtins.ListSerializer(ModDto.serializer()))

        /** Serializer for the `/mods/{id}/files` payload shape `{ "data": [ ... ] }`. */
        val ModFileListSerializer: KSerializer<List<ModFileDto>> =
            DataResponseSerializer(kotlinx.serialization.builtins.ListSerializer(ModFileDto.serializer()))
    }
}

/** `{ "data": ... }` envelope serializer shared by CurseForge endpoints. */
internal class DataResponseSerializer<T>(
    private val valueSerializer: KSerializer<T>,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("com.lumen.launcher.mods.DataResponse")

    override fun deserialize(decoder: Decoder): T {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("DataResponseSerializer needs a JSON decoder")
        val element = jsonDecoder.decodeJsonElement()
        val data = (element as? JsonObject)?.get("data")
            ?: error("CurseForge ответ не содержит data")
        return Json.decodeFromJsonElement(valueSerializer, data)
    }

    override fun serialize(encoder: Encoder, value: T) {
        val json = Json
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("CurseForgeDataResponseSerializer needs a JSON encoder")
        jsonEncoder.encodeJsonElement(buildJsonObject {
            put("data", json.encodeToJsonElement(valueSerializer, value))
        })
    }
}

/** Minimal fingerprint match result returned by CurseForge `/v1/fingerprints`. */
data class CurseForgeFingerprintMatch(
    val projectId: String,
    val fileId: String,
    val sha1: String?,
)

/** CurseForge class ids: 6 mods, 12 resource packs, 6552 shaders, 6945 data packs. */
internal fun ModProjectType.classId(): Int = when (this) {
    ModProjectType.MOD -> 6
    ModProjectType.RESOURCEPACK -> 12
    ModProjectType.SHADER -> 6552
    ModProjectType.DATAPACK -> 6945
}

/** CurseForge modLoaderType: 1 Forge, 4 Fabric, 5 Quilt, 6 NeoForge. */
internal fun LoaderKind.curseForgeLoaderType(): Int = when (this) {
    LoaderKind.FORGE -> 1
    LoaderKind.FABRIC -> 4
    LoaderKind.QUILT -> 5
    LoaderKind.NEOFORGE -> 6
}
