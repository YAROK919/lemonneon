package com.lumen.launcher.servers

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Atomic disk cache for a catalog snapshot with a configurable freshness window. */
class ServerCatalogCache(
    private val path: Path = AppPaths.cache.resolve("server-catalog.json"),
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class Stored(
        val fetchedAt: Long,
        val source: String,
        val entries: List<DirectoryServer>,
    )

    private val lock = ReentrantLock()

    fun isFresh(ttlMillis: Long): Boolean {
        val loaded = load() ?: return false
        return loaded.entries.isNotEmpty() && clock() - loaded.fetchedAt in 0..ttlMillis
    }

    fun load(): ServerCatalogSnapshot? = lock.withLock {
        if (!Files.isRegularFile(path)) return@withLock null
        runCatching {
            val stored = json.decodeFromString(Stored.serializer(), Files.readString(path))
            ServerCatalogSnapshot(stored.fetchedAt, stored.source, stored.entries)
        }.onFailure {
            // A truncated or schema-changed cache must not break startup; treat it as a miss.
            if (it is SerializationException || it is IllegalArgumentException) {
                runCatching { Files.deleteIfExists(path) }
            }
        }.getOrNull()
    }

    fun save(snapshot: ServerCatalogSnapshot) {
        lock.withLock {
            runCatching {
                Files2.ensureParent(path)
                val part = Files2.partFile(path)
                Files.writeString(part, json.encodeToString(
                    Stored.serializer(),
                    Stored(snapshot.fetchedAt, snapshot.source, snapshot.entries),
                ))
                Files2.atomicMove(part, path)
            }
        }
    }
}
