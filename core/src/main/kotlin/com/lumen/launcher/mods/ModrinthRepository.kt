package com.lumen.launcher.mods

import com.lumen.launcher.downloader.DownloadRequest
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Modrinth v2 HTTP client (https://api.modrinth.com/v2).
 *
 * Search facets are JSON-encoded arrays (`[["versions:1.21.4"],["categories:fabric"]]`)
 * passed as a query parameter; all payloads are parsed by kotlinx.serialization, never regex.
 */
class ModrinthRepository(
    private val client: HttpClient,
    private val modsDir: Path = Paths.get("mods"),
    private val baseUrl: String = BASE,
) : ModRepository {

    private val log = Log.get("ModrinthRepository")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Serializable
    private data class SearchHit(
        @SerialName("project_id") val projectId: String = "",
        @SerialName("project_type") val projectType: String = "",
        val slug: String = "",
        val title: String = "",
        val description: String = "",
        val author: String = "",
        @SerialName("icon_url") val iconUrl: String? = null,
        val downloads: Long = 0,
        val categories: List<String> = emptyList(),
    )

    @Serializable
    private data class SearchResponse(
        val hits: List<SearchHit> = emptyList(),
        /** Total hits for the query; Modrinth sends it alongside `offset`/`limit`. */
        @SerialName("total_hits") val totalHits: Int? = null,
        val offset: Int? = null,
        val limit: Int? = null,
    )

    @Serializable
    private data class ProjectDto(
        val id: String = "",
        val slug: String = "",
        val title: String = "",
        val description: String = "",
        val author: String? = null,
        @SerialName("icon_url") val iconUrl: String? = null,
        val downloads: Long = 0,
        val categories: List<String> = emptyList(),
        @SerialName("project_type") val projectType: String = "mod",
    )

    @Serializable
    private data class VersionDto(
        @SerialName("date_published") val datePublished: String? = null,
        val id: String = "",
        @SerialName("project_id") val projectId: String = "",
        @SerialName("version_number") val versionNumber: String = "",
        @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
        val loaders: List<String> = emptyList(),
        val files: List<VersionFileDto> = emptyList(),
        val dependencies: List<DependencyDto> = emptyList(),
        @SerialName("version_type") val versionType: String = "release",
    )

    @Serializable
    private data class VersionFileDto(
        val url: String = "",
        val filename: String = "",
        val primary: Boolean = false,
        val size: Long = 0,
        val hashes: HashesDto = HashesDto(),
    )

    @Serializable
    private data class HashesDto(
        val sha1: String? = null,
        @SerialName("sha512") val sha512: String? = null,
    )

    @Serializable
    private data class DependencyDto(
        @SerialName("project_id") val projectId: String? = null,
        @SerialName("version_id") val versionId: String? = null,
        @SerialName("dependency_type") val dependencyType: String = "required",
    )

    @Serializable
    private data class HashLookupRequest(
        val hashes: List<String>,
        val algorithm: String,
    )

    @Serializable
    private data class HashUpdateRequest(
        val hashes: List<String>,
        val algorithm: String,
        val loaders: List<String>,
        @SerialName("game_versions") val gameVersions: List<String>,
    )

    override suspend fun search(
        query: String,
        gameVersion: String?,
        loader: LoaderKind?,
        type: ModProjectType,
        offset: Int,
        limit: Int,
    ): CatalogPageResult {
        val facets = buildFacets(gameVersion, loader, type)
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 100)
        val body = client.get("$baseUrl/search") {
            parameter("query", query)
            parameter("facets", facets)
            parameter("offset", safeOffset)
            parameter("limit", safeLimit)
            parameter("index", "relevance")
        }.let { response ->
            requireSuccess(response.status.value, "Modrinth")
            response.bodyAsText()
        }
        return decodeSearch(body, safeOffset, safeLimit)
    }

    override suspend fun project(idOrSlug: String): ModProject? {
        val response = client.get("$baseUrl/project/${idOrSlug.encodeURLPathPart()}")
        if (response.status.value == 404) return null
        requireSuccess(response.status.value, "Modrinth")
        val dto = decodeOne(response.bodyAsText(), ProjectDto.serializer()) ?: return null
        return dto.toProject()
    }

    override suspend fun versions(
        projectId: String,
        gameVersion: String?,
        loader: LoaderKind?,
    ): List<ModVersion> {
        val response = client.get("$baseUrl/project/${projectId.encodeURLPathPart()}/version") {
            if (!gameVersion.isNullOrBlank()) {
                parameter("game_versions", """["${gameVersion.lowercase()}"]""")
            }
            if (loader != null) {
                parameter("loaders", """["${loader.name.lowercase()}"]""")
            }
        }
        if (response.status.value == 404) return emptyList()
        requireSuccess(response.status.value, "Modrinth")
        val element = parse(response.bodyAsText()) ?: return emptyList()
        if (element !is JsonArray) return emptyList()
        val versions = element.mapNotNull { decodeElement(it, VersionDto.serializer()) }
        return versions
            .sortedByDescending { it.datePublished ?: "" }
            .map { it.toVersion() }
    }

    override suspend fun resolveDownload(version: ModVersion): DownloadRequest {
        if (version.downloadUrl.isBlank()) {
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "У версии ${version.versionNumber} нет файла для скачивания.",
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

    /**
     * Resolve the latest compatible version for a batch of local file hashes in one POST call.
     *
     * Keys in the returned map are normalized lowercase hashes matching the input list.
     */
    suspend fun latestUpdatesByHash(
        hashes: List<String>,
        gameVersion: String,
        loader: LoaderKind,
        algorithm: String = "sha512",
    ): Map<String, ModVersion> {
        val cleaned = hashes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return emptyMap()
        val payload = json.encodeToString(
            HashUpdateRequest.serializer(),
            HashUpdateRequest(
                hashes = cleaned,
                algorithm = algorithm,
                loaders = listOf(loader.apiToken),
                gameVersions = listOf(gameVersion.lowercase()),
            ),
        )
        val response = client.post("$baseUrl/version_files/update") {
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        if (response.status.value == 404) return emptyMap()
        requireSuccess(response.status.value, "Modrinth")
        val decoded = runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), VersionDto.serializer()), response.bodyAsText())
        }.getOrElse {
            log.warn("Modrinth batch update JSON parse failed: {}", it.message)
            emptyMap()
        }
        return decoded.entries.associate { (hash, dto) -> hash.lowercase() to dto.toVersion() }
    }

    /** Identify currently installed versions by SHA-1 or SHA-512 hash in one POST call. */
    suspend fun currentVersionsByHash(
        hashes: List<String>,
        algorithm: String = "sha512",
    ): Map<String, ModVersion> {
        val cleaned = hashes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return emptyMap()
        val payload = json.encodeToString(
            HashLookupRequest.serializer(),
            HashLookupRequest(hashes = cleaned, algorithm = algorithm),
        )
        val response = client.post("$baseUrl/version_files") {
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
        if (response.status.value == 404) return emptyMap()
        requireSuccess(response.status.value, "Modrinth")
        val decoded = runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), VersionDto.serializer()), response.bodyAsText())
        }.getOrElse {
            log.warn("Modrinth hash lookup JSON parse failed: {}", it.message)
            emptyMap()
        }
        return decoded.entries.associate { (hash, dto) -> hash.lowercase() to dto.toVersion() }
    }

    /** Fetch project metadata (including human-readable titles) for a batch of project ids. */
    suspend fun projectsByIds(ids: List<String>): Map<String, ModProject> {
        val cleaned = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return emptyMap()
        val encodedIds = json.encodeToString(ListSerializer(String.serializer()), cleaned)
        val response = client.get("$baseUrl/projects") {
            parameter("ids", encodedIds)
        }
        if (response.status.value == 404) return emptyMap()
        requireSuccess(response.status.value, "Modrinth")
        val decoded = runCatching {
            json.decodeFromString(ListSerializer(ProjectDto.serializer()), response.bodyAsText())
        }.getOrElse {
            log.warn("Modrinth batch projects JSON parse failed: {}", it.message)
            emptyList()
        }
        return decoded.map { it.toProject() }.associateBy { it.id }
    }

    // -- internals ----------------------------------------------------------

    /**
     * Facets for a search.
     *
     * The loader facet is applied to mods only. Shaders and resource packs are not tagged with
     * `categories:fabric` / `forge` — an Iris shader carries `categories:iris`, a pack carries
     * nothing at all — so sending that facet for them returns an empty page, which is exactly the
     * "Шейдеры tab shows nothing" symptom. Game version still applies everywhere.
     */
    private fun buildFacets(gameVersion: String?, loader: LoaderKind?, type: ModProjectType): String {
        val facets = buildList {
            if (!gameVersion.isNullOrBlank()) add("""["versions:${gameVersion.lowercase()}"]""")
            if (loader != null && type == ModProjectType.MOD) {
                add("""["categories:${loader.name.lowercase()}"]""")
            }
            add("""["project_type:${type.modrinthToken()}"]""")
        }
        return facets.joinToString(",", "[", "]")
    }

    private fun decodeSearch(body: String, offset: Int, limit: Int): CatalogPageResult {
        val empty = CatalogPageResult(page = CatalogPagination.pageOf(offset, limit), offset = offset, pageSize = limit)
        val element = parse(body) ?: return empty
        val dto = decodeElement(element, SearchResponse.serializer()) ?: return empty
        return CatalogPagination.page(
            items = dto.hits.map { it.toProject() },
            offset = dto.offset ?: offset,
            pageSize = dto.limit ?: limit,
            totalCount = dto.totalHits,
        )
    }

    private fun parse(body: String): JsonElement? =
        runCatching { json.parseToJsonElement(body) }.getOrElse {
            log.warn("Modrinth JSON не распознан: ${it.message}")
            null
        }

    private fun <T> decodeOne(body: String, serializer: KSerializer<T>): T? =
        parse(body)?.let { decodeElement(it, serializer) }

    private fun <T> decodeElement(element: JsonElement, serializer: KSerializer<T>): T? =
        runCatching { json.decodeFromJsonElement(serializer, element) }.getOrElse {
            log.warn("Modrinth элемент пропущен: ${it.message}")
            null
        }

    private fun requireSuccess(status: Int, service: String) {
        if (status < 200 || status >= 300) {
            throw lumenError(
                ErrorCode.NETWORK,
                "$service вернул $status. Попробуйте позже.",
                RecoveryAction.Retry,
            )
        }
    }

    private fun SearchHit.toProject(): ModProject = ModProject(
        id = projectId,
        source = ModSource.MODRINTH,
        slug = slug,
        title = title,
        description = description,
        author = author,
        iconUrl = iconUrl,
        downloads = downloads,
        categories = categories,
        projectType = modrinthProjectType(projectType),
    )

    private fun ProjectDto.toProject(): ModProject = ModProject(
        id = id,
        source = ModSource.MODRINTH,
        slug = slug.ifBlank { id },
        title = title,
        description = description,
        author = author.orEmpty(),
        iconUrl = iconUrl,
        downloads = downloads,
        categories = categories,
        projectType = modrinthProjectType(this.projectType),
    )

    private fun VersionDto.toVersion(): ModVersion {
        // Prefer the primary file; fall back to the first file with a usable URL.
        val file = files.firstOrNull { it.primary && it.url.isNotBlank() }
            ?: files.firstOrNull { it.url.isNotBlank() }
        return ModVersion(
            id = id,
            projectId = projectId,
            source = ModSource.MODRINTH,
            versionNumber = versionNumber,
            gameVersions = gameVersions,
            loaders = loaders.mapNotNull { LoaderKind.fromApiToken(it) },
            downloadUrl = file?.url.orEmpty(),
            fileName = file?.filename.orEmpty(),
            sha1 = file?.hashes?.sha1,
            fileSize = file?.size ?: 0L,
            dependencies = dependencies.map { dep ->
                ModDependency(
                    projectId = dep.projectId,
                    source = ModSource.MODRINTH,
                    versionId = dep.versionId,
                    dependencyType = dep.dependencyType,
                )
            },
            releaseChannel = versionType,
            sha512 = file?.hashes?.sha512,
        )
    }

    companion object {
        const val BASE = "https://api.modrinth.com/v2"
    }
}

/** Map Modrinth `project_type` onto the shared enum. */
internal fun modrinthProjectType(token: String): ModProjectType = when (token.lowercase()) {
    "shader" -> ModProjectType.SHADER
    "resourcepack" -> ModProjectType.RESOURCEPACK
    "datapack" -> ModProjectType.DATAPACK
    else -> ModProjectType.MOD
}

/** Modrinth `project_type` token for a shared project type. */
internal fun ModProjectType.modrinthToken(): String = when (this) {
    ModProjectType.MOD -> "mod"
    ModProjectType.SHADER -> "shader"
    ModProjectType.RESOURCEPACK -> "resourcepack"
    ModProjectType.DATAPACK -> "datapack"
}
