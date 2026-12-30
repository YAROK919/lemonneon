package com.lumen.launcher.versions

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.ErrorCode
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Hashes
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.RecoveryAction
import com.lumen.launcher.util.lumenError
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * The version manifest pipeline: Mojang's `version_manifest_v2.json` → cached catalogue →
 * resolved, merged, launchable [MinecraftVersion].
 *
 * Design rules taken from the spec:
 * - **JSON only through kotlinx.serialization.** No regex anywhere.
 * - **HTTPS only.** A manifest URL that is not `https://` is refused outright.
 * - **Integrity.** The per-version JSON is verified against the SHA-1 published in the
 *   manifest before it is cached or used.
 * - **Offline tolerance without silence.** A stale cache keeps the launcher usable when the
 *   network is down; the failure is recorded in [lastRefreshError] so the UI can say so.
 */
class VersionRepository(
    private val client: HttpClient,
    private val db: Db? = null,
    private val userAgent: String = "LumenLauncher/1.0",
    private val versionsRoot: Path = AppPaths.versions,
    private val manifestTtlMs: Long = 10 * 60 * 1000L,
) {

    private val log = Log.get("VersionRepository")

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
    }

    private val mutex = Mutex()

    @Volatile
    private var cachedManifest: VersionManifest? = null

    /** Human-readable reason the last refresh fell back to cache, or `null` when it worked. */
    @Volatile
    var lastRefreshError: String? = null
        private set

    // -----------------------------------------------------------------------
    // Manifest
    // -----------------------------------------------------------------------

    /**
     * The catalogue of versions, from cache when it is fresh, otherwise from Mojang.
     *
     * @param force ignore the TTL and the in-memory copy.
     */
    suspend fun manifest(force: Boolean = false): VersionManifest = mutex.withLock {
        if (!force) cachedManifest?.let { return@withLock it }

        val cachedBody = readCachedManifest()
        val cachedAt = cachedAt()
        val fresh = cachedBody != null && cachedAt != null &&
            (System.currentTimeMillis() - cachedAt) < manifestTtlMs

        if (!force && cachedBody != null && fresh) {
            val parsed = parseManifest(cachedBody)
            if (parsed != null) {
                cachedManifest = parsed
                return@withLock parsed
            }
        }

        val fetched = runCatching { fetchManifestBody() }
        fetched.onSuccess { body ->
            val parsed = parseManifest(body) ?: throw lumenError(
                ErrorCode.CORRUPT_MANIFEST,
                "Список версий Minecraft повреждён. Попробуйте обновить его в настройках.",
                RecoveryAction.Retry,
            )
            storeManifest(body)
            cachedManifest = parsed
            lastRefreshError = null
        }.onFailure { t ->
            val message = (t as? Throwable)?.message ?: "нет связи с сервером Mojang"
            log.warn("Не удалось обновить список версий: {}", message)
            lastRefreshError = "Нет связи с сервером Mojang. Показаны сохранённые версии."
        }

        cachedManifest?.let { return@withLock it }

        val stale = cachedBody ?: throw lumenError(
            ErrorCode.NETWORK,
            "Не удалось получить список версий Minecraft. Проверьте интернет и повторите.",
            RecoveryAction.Retry,
            fetched.exceptionOrNull(),
        )
        parseManifest(stale)?.also { cachedManifest = it } ?: throw lumenError(
            ErrorCode.CORRUPT_MANIFEST,
            "Сохранённый список версий Minecraft повреждён.",
            RecoveryAction.Retry,
        )
    }

    /** Entries of one channel, newest first (manifest order is already newest first). */
    suspend fun entries(channel: VersionChannel? = null): List<VersionEntry> {
        val all = manifest().versions
        return if (channel == null) all else all.filter { it.channel == channel }
    }

    /** Case-insensitive substring search over version ids; [channel] narrows the set. */
    suspend fun search(query: String, channel: VersionChannel? = null): List<VersionEntry> {
        val trimmed = query.trim()
        val source = entries(channel)
        if (trimmed.isEmpty()) return source
        val needle = trimmed.lowercase()
        // Version ids are the user's mental model ("1.20.4", "23w45a"), so match those only.
        return source.filter { it.id.lowercase().contains(needle) }
    }

    /** The "latest release/snapshot" ids Mojang publishes in the manifest header. */
    suspend fun latest(): LatestVersions? = manifest().latest

    /** The entry of the newest release or snapshot, as published by Mojang. */
    suspend fun latestEntry(channel: VersionChannel = VersionChannel.RELEASE): VersionEntry? {
        val latest = manifest().latest
        val id = when (channel) {
            VersionChannel.RELEASE -> latest?.release
            VersionChannel.SNAPSHOT -> latest?.snapshot
            else -> null
        }
        if (id.isNullOrBlank()) return null
        return manifest().versions.firstOrNull { it.id == id }
    }

    /**
     * Pin a version in the launcher (the "latest" choice in the version picker). The pin is
     * metadata, not a copy: it survives restarts and is read back by [pinnedId].
     */
    fun pin(versionId: String?) {
        val database = db ?: return
        runCatching { Queries.setMeta(database, KEY_PINNED, versionId.orEmpty()) }
            .onFailure { log.warn("Не удалось закрепить версию: {}", it.message) }
    }

    fun pinnedId(): String? = db?.let { database ->
        Queries.getMeta(database, KEY_PINNED)?.takeIf { it.isNotBlank() }
    }

    // -----------------------------------------------------------------------
    // Resolution
    // -----------------------------------------------------------------------

    /**
     * Resolve [versionId] to a complete, merged version.
     *
     * Order of precedence: a profile written by the loader installer under
     * `versions/<id>/<id>.json`, then the launcher's database cache, then Mojang's CDN.
     * A loader profile (`inheritsFrom`) is resolved against its parent recursively and merged
     * with [VersionMerger]; cycles are refused instead of looping.
     */
    suspend fun resolve(versionId: String, stack: List<String> = emptyList()): MinecraftVersion {
        if (versionId in stack) {
            throw lumenError(
                ErrorCode.CORRUPT_MANIFEST,
                "Профиль версии $versionId ссылается сам на себя. Удалите его и установите заново.",
                RecoveryAction.OpenVersionPicker,
            )
        }
        val chain = stack + versionId

        val raw = loadLocal(versionId) ?: loadCached(versionId) ?: fetchVersionJson(versionId)

        if (!VersionMerger.needsInheritance(raw)) return raw

        val parentId = raw.inheritsFrom!!
        // The loader overlay usually lives only on disk; the parent should be cached or remote.
        val parent = resolve(parentId, chain)
        return VersionMerger.merge(parent, raw)
    }

    /** True when a profile for [versionId] exists locally (installed loader or cached JSON). */
    fun isAvailableOffline(versionId: String): Boolean =
        loadLocal(versionId) != null || (db != null && Queries.loadVersionJson(db, versionId) != null)

    /** Every locally installed profile id, newest first by directory name. */
    fun installedVersionIds(): List<String> {
        val fromDisk = Files2.listDir(versionsRoot)
            .filter { Files2.isDir(it) }
            .mapNotNull { dir ->
                val id = dir.fileName.toString()
                if (Files2.isFile(dir.resolve("$id.json"))) id else null
            }
        val fromDb = db?.let { Queries.loadVersionRows(it).map { row -> row.id } } ?: emptyList()
        return (fromDisk + fromDb).distinct().sortedDescending()
    }

    // -----------------------------------------------------------------------
    // Fetching
    // -----------------------------------------------------------------------

    private suspend fun fetchManifestBody(): String {
        var last: Throwable? = null
        repeat(3) { attempt ->
            try {
                val response = client.get(MANIFEST_URL) { header("User-Agent", userAgent) }
                val status = response.status.value
                if (status in 200..299) return response.bodyAsText()
                last = lumenError(
                    ErrorCode.NETWORK,
                    "Сервер Mojang вернул код $status при загрузке списка версий.",
                    RecoveryAction.Retry,
                )
            } catch (t: Throwable) {
                last = t
            }
            delay(900L * (attempt + 1))
        }
        throw last ?: lumenError(
            ErrorCode.NETWORK,
            "Не удалось загрузить список версий Minecraft.",
            RecoveryAction.Retry,
        )
    }

    private suspend fun fetchVersionJson(versionId: String): MinecraftVersion {
        val entry = manifest().versions.firstOrNull { it.id == versionId }
        if (entry == null) {
            // A loader profile that is neither installed nor in the manifest: give a precise
            // recovery action instead of a generic "not found".
            val local = loadLocal(versionId)
            if (local != null) return local
            throw lumenError(
                ErrorCode.NOT_FOUND,
                "Версия «$versionId» не найдена ни на серверах Mojang, ни локально.",
                RecoveryAction.OpenVersionPicker,
            )
        }
        requireHttps(entry.url)

        val body = fetchBody(entry.url, "JSON версии $versionId")
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        entry.sha1?.let { expected ->
            val actual = Hashes.sha1(bytes)
            if (!Hashes.constantTimeEquals(actual.lowercase(), expected.lowercase())) {
                throw lumenError(
                    ErrorCode.INTEGRITY,
                    "Контрольная сумма JSON версии $versionId не совпала — файл отклонён.",
                    RecoveryAction.Retry,
                )
            }
        }
        val parsed = runCatching { json.decodeFromString(MinecraftVersion.serializer(), body) }
            .getOrElse { t ->
                throw lumenError(
                    ErrorCode.CORRUPT_MANIFEST,
                    "JSON версии $versionId повреждён.",
                    RecoveryAction.Retry,
                    t,
                )
            }

        storeVersion(entry, body)
        return parsed
    }

    private suspend fun fetchBody(url: String, label: String): String {
        requireHttps(url)
        var last: Throwable? = null
        repeat(3) { attempt ->
            try {
                val response = client.get(url) { header("User-Agent", userAgent) }
                val status = response.status.value
                if (status in 200..299) return response.bodyAsText()
                last = lumenError(
                    ErrorCode.NETWORK,
                    "Сервер Mojang вернул код $status при загрузке $label.",
                    RecoveryAction.Retry,
                )
            } catch (t: Throwable) {
                last = t
            }
            delay(700L * (attempt + 1))
        }
        throw last ?: lumenError(ErrorCode.NETWORK, "Не удалось загрузить $label.", RecoveryAction.Retry)
    }

    private fun requireHttps(url: String) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw lumenError(
                ErrorCode.PLATFORM,
                "Список версий указывает небезопасный адрес. Соединение отклонено.",
            )
        }
    }

    // -----------------------------------------------------------------------
    // Local state
    // -----------------------------------------------------------------------

    private fun loadLocal(versionId: String): MinecraftVersion? {
        val safe = sanitizeId(versionId) ?: return null
        val file = versionsRoot.resolve(safe).resolve("$safe.json")
        if (!Files2.isFile(file)) return null
        return runCatching {
            json.decodeFromString(MinecraftVersion.serializer(), Files.readString(file))
        }.onFailure { log.warn("Локальный профиль {} не распознан: {}", versionId, it.message) }
            .getOrNull()
    }

    private fun loadCached(versionId: String): MinecraftVersion? {
        val database = db ?: return null
        val body = Queries.loadVersionJson(database, versionId) ?: return null
        return runCatching {
            json.decodeFromString(MinecraftVersion.serializer(), body)
        }.getOrNull()
    }

    private suspend fun storeVersion(entry: VersionEntry, body: String) {
        val database = db
        if (database != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    Queries.upsertVersion(
                        db = database,
                        id = entry.id,
                        type = entry.type,
                        url = entry.url,
                        sha1 = entry.sha1,
                        time = entry.releaseTime?.let(::parseIsoMillis),
                        json = body,
                    )
                }.onFailure { log.warn("Не удалось сохранить версию {}: {}", entry.id, it.message) }
            }
        }
        // A copy on disk makes the version usable even before the database is opened.
        val safe = sanitizeId(entry.id) ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = Files2.ensureDir(versionsRoot.resolve(safe))
                val target = dir.resolve("$safe.json")
                val part = Files2.partFile(target)
                Files.write(part, body.toByteArray(StandardCharsets.UTF_8))
                Files2.atomicMove(part, target)
            }.onFailure { log.warn("Не удалось записать JSON версии {}: {}", entry.id, it.message) }
        }
    }

    private fun readCachedManifest(): String? =
        db?.let { Queries.getMeta(it, KEY_MANIFEST) }?.takeIf { it.isNotBlank() }

    private fun cachedAt(): Long? =
        db?.let { Queries.getMeta(it, KEY_MANIFEST_AT)?.toLongOrNull() }

    private fun storeManifest(body: String) {
        val database = db ?: return
        runCatching {
            Queries.setMeta(database, KEY_MANIFEST, body)
            Queries.setMeta(database, KEY_MANIFEST_AT, System.currentTimeMillis().toString())
        }.onFailure { log.warn("Не удалось сохранить список версий: {}", it.message) }
    }

    private fun parseManifest(body: String): VersionManifest? = runCatching {
        json.decodeFromString(VersionManifest.serializer(), body)
    }.onFailure { log.warn("Список версий не распознан: {}", it.message) }.getOrNull()

    /**
     * Version ids become directory names, so they are restricted to the characters Mojang
     * actually uses (`1.20.1`, `23w45a`, `fabric-loader-0.16.9-1.21.1`). Anything else is
     * refused — a manifest cannot be allowed to write outside `versions/`.
     */
    fun sanitizeId(id: String): String? = com.lumen.launcher.util.Sanitizers.versionId(id)

    private fun parseIsoMillis(text: String): Long? = runCatching {
        java.time.Instant.parse(text).toEpochMilli()
    }.getOrNull()

    private companion object {
        const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        const val KEY_MANIFEST = "versions.manifest"
        const val KEY_MANIFEST_AT = "versions.manifest.at"
        const val KEY_PINNED = "versions.pinned"
    }
}