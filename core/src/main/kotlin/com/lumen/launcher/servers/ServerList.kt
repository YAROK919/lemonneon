package com.lumen.launcher.servers

import com.lumen.launcher.db.Db
import com.lumen.launcher.db.Queries
import com.lumen.launcher.db.ServerRow
import com.lumen.launcher.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A saved multiplayer entry. */
@Serializable
data class FavouriteServer(
    val name: String,
    val host: String,
    val port: Int = 25565,
    /** Row id in the `servers` table; 0 until the entry has been persisted. */
    val id: Long = 0,
    /** User-visible cluster ("Мои серверы", "Мини-игры", …). */
    val groupName: String = "Мои серверы",
    /** `user`, `seeded` or `lan`. */
    val origin: String = "user",
    val lastSeenAt: Long? = null,
    /** Optional bound instance ID launched automatically on 1-click server play. */
    val instanceId: Long? = null,
) {
    val key: String get() = "$host:$port"
}

/**
 * Persistent server directory: favourites, the curated public list and the LAN scan results.
 *
 * Before 1.0.1 the favourites lived in the `meta` table as one JSON blob, which made it impossible
 * to group entries, to record when a server was last reached, or to upsert a LAN discovery without
 * duplicating it on every sweep. They now live in a real table. The old blob is still read once, on
 * first access, so an existing installation keeps its list.
 */
class ServerList(private val db: Db) {

    companion object {
        /** `meta` key that held the pre-1.0.1 favourites blob. Read once, then left alone. */
        const val META_KEY = "servers.favourites"

        /** Where the curated public servers are filed. */
        const val PUBLIC_GROUP = "Публичные"

        const val ORIGIN_USER = "user"
        const val ORIGIN_SEEDED = "seeded"
        const val ORIGIN_LAN = "lan"

        private const val REFRESH_PARALLELISM = 6

        /** Ping timeout: four seconds covers a transatlantic handshake with SRV resolution,
         * while a dead entry still releases its refresh slot quickly. */
        const val PING_TIMEOUT_MS = 4_000

        /** Multicast group and port Minecraft's own "Local Network" scan announces on. */
        const val LAN_MULTICAST_ADDRESS = "224.0.2.60"
        const val LAN_PORT = 4445

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        private val listSerializer =
            kotlinx.serialization.builtins.ListSerializer(FavouriteServer.serializer())
    }

    private val log = Log.get("ServerList")

    // -- reading ------------------------------------------------------------

    /**
     * Every entry, in the user's order, with the import of the legacy blob done on the first call
     * so a pre-1.0.1 install opens with its own list rather than an empty one.
     */
    fun list(): List<FavouriteServer> {
        importLegacyOnce()
        return Queries.loadServers(db).map(::toFavourite)
    }

    /** Entries of one group, or of one origin when [groupName] is null. */
    fun listGroup(groupName: String?): List<FavouriteServer> {
        importLegacyOnce()
        return list().filter { groupName == null || it.groupName == groupName }
    }

    fun listByOrigin(origin: String): List<FavouriteServer> {
        importLegacyOnce()
        return list().filter { it.origin == origin }
    }

    fun count(): Long = Queries.countServers(db)

    // -- writing ------------------------------------------------------------

    /**
     * Add or update by address. The address is the identity: renaming an entry never creates a
     * second row for the same server, and the LAN scanner can upsert freely.
     */
    fun add(server: FavouriteServer): FavouriteServer {
        val normalized = normalize(server)
        val id = Queries.upsertServer(db, normalized.toRow())
        return normalized.copy(id = id)
    }

    fun update(
        id: Long,
        name: String,
        host: String,
        port: Int,
        groupName: String,
        instanceId: Long? = null,
        updateInstanceId: Boolean = false,
    ) {
        Queries.updateServer(
            db = db,
            id = id,
            name = name,
            host = host,
            port = port,
            groupName = groupName,
            iconUrl = null,
            instanceId = instanceId,
            updateInstanceId = updateInstanceId,
        )
    }

    /** Bind or unbind an instance to a saved server for one-click launch. */
    fun bindInstance(id: Long, instanceId: Long?) =
        Queries.setServerInstance(db, id, instanceId)

    fun remove(host: String, port: Int = 25565): Boolean {
        val row = Queries.findServerByAddress(db, host, port) ?: return false
        Queries.deleteServer(db, row.id)
        return true
    }

    fun removeById(id: Long) = Queries.deleteServer(db, id)

    fun touch(id: Long, seenAt: Long = System.currentTimeMillis()) =
        Queries.touchServer(db, id, seenAt)

    // -- seeding ------------------------------------------------------------

    /**
     * Write the curated public servers the first time the directory is used, so the "Публичные"
     * tab is never an empty list on a fresh install. Returns how many entries were added.
     *
     * Existing rows are never touched: a user who deleted a public entry has deleted it.
     */
    fun ensureSeeds(): Int {
        importLegacyOnce()
        val present = Queries.loadServers(db)
            .map { "${it.host}:${it.port}" }
            .toMutableSet()
        var added = 0
        for (entry in PublicServers.entries) {
            val key = "${entry.host}:${entry.port}"
            if (key in present) continue
            Queries.upsertServer(
                db,
                ServerRow(
                    name = entry.name,
                    host = entry.host,
                    port = entry.port,
                    iconUrl = entry.iconUrl,
                    groupName = PUBLIC_GROUP,
                    origin = ORIGIN_SEEDED,
                ),
            )
            present += key
            added++
        }
        if (added > 0) log.info("Добавлено публичных серверов в каталог: {}", added)
        return added
    }

    // -- status -------------------------------------------------------------

    /** Ping every entry with at most six concurrent sockets; failures yield a `null` status. */
    suspend fun refreshAll(): List<Pair<FavouriteServer, ServerStatus?>> =
        withContext(Dispatchers.IO) {
            val entries = list()
            if (entries.isEmpty()) return@withContext emptyList()
            val gate = Semaphore(REFRESH_PARALLELISM)
            val now = System.currentTimeMillis()
            val results = coroutineScope {
                entries.map { entry ->
                    async {
                        gate.withPermit {
                            val status = runCatching {
                                ServerPing.pingBlocking(entry.host, entry.port, PING_TIMEOUT_MS)
                            }
                                .onFailure {
                                    log.debug("Пинг {}:{} не удался: {}", entry.host, entry.port, it.message)
                                }
                                .getOrNull()
                            entry to status
                        }
                    }
                }.awaitAll()
            }
            // A successful ping is the only thing that counts as "seen"; a timeout must not
            // promote an entry to the top of the history list.
            results.forEach { (entry, status) ->
                if (status != null) Queries.touchServer(db, entry.id, now)
            }
            results
        }

    /** Ping exactly one entry; used by the per-row refresh and the play button's reachability check. */
    suspend fun refreshOne(server: FavouriteServer): ServerStatus? = withContext(Dispatchers.IO) {
        val status = runCatching { ServerPing.pingBlocking(server.host, server.port) }.getOrNull()
        if (status != null) Queries.touchServer(db, server.id, System.currentTimeMillis())
        status
    }

    /** Recently reached entries, newest first — the "История" tab. */
    fun history(limit: Int = 30): List<FavouriteServer> =
        list().filter { it.lastSeenAt != null }
            .sortedByDescending { it.lastSeenAt ?: 0L }
            .take(limit)

    // -- internals ----------------------------------------------------------

    private var imported = false

    /**
     * One-shot import of the pre-table favourites blob.
     *
     * Guarded by a flag and by the table already having rows, so a corrupt blob cannot be re-read
     * into a list the user has since curated.
     */
    private fun importLegacyOnce() {
        if (imported) return
        imported = true
        if (Queries.countServers(db) > 0) return
        val raw = Queries.getMeta(db, META_KEY) ?: return
        val legacy = try {
            json.decodeFromString(listSerializer, raw)
        } catch (e: SerializationException) {
            log.warn("Старый список серверов не разобран: {}", e.message)
            null
        } catch (e: IllegalArgumentException) {
            log.warn("Старый список серверов не разобран: {}", e.message)
            null
        } ?: return
        legacy.forEach { entry ->
            runCatching { Queries.upsertServer(db, normalize(entry).toRow()) }
                .onFailure { log.warn("Не удалось перенести сервер {}: {}", entry.host, it.message) }
        }
        log.info("Перенесено серверов из старого формата: {}", legacy.size)
    }

    private fun normalize(server: FavouriteServer): FavouriteServer {
        val host = server.host.trim().removePrefix("minecraft://").removeSuffix("/")
        val name = server.name.trim().ifEmpty { host }
        val port = if (server.port in 1..65535) server.port else 25565
        require(host.isNotEmpty()) { "Адрес сервера не может быть пустым." }
        val group = server.groupName.trim().ifEmpty { "Мои серверы" }
        return FavouriteServer(
            name = name,
            host = host,
            port = port,
            groupName = group,
            origin = server.origin,
            lastSeenAt = server.lastSeenAt,
            instanceId = server.instanceId,
        )
    }

    private fun FavouriteServer.toRow(): ServerRow = ServerRow(
        id = id,
        name = name,
        host = host,
        port = port,
        iconUrl = null,
        groupName = groupName,
        origin = origin,
        lastSeenAt = lastSeenAt,
        instanceId = instanceId,
    )

    private fun toFavourite(row: ServerRow): FavouriteServer = FavouriteServer(
        name = row.name,
        host = row.host,
        port = row.port,
        id = row.id,
        groupName = row.groupName,
        origin = row.origin,
        lastSeenAt = row.lastSeenAt,
        instanceId = row.instanceId,
    )
}

/**
 * The curated public list.
 *
 * Kept as data, not as a downloaded index: these are long-lived, well-known addresses, and a list
 * baked into the launcher cannot fail to load, cannot be tampered with on the wire, and gives the
 * "Публичные" tab content on the first launch without a network round trip.
 */
object PublicServers {

    data class Entry(
        val name: String,
        val host: String,
        val port: Int = 25565,
        val blurb: String,
        val iconUrl: String? = null,
    )

    val entries: List<Entry> = FallbackServers.entries.map { entry ->
        Entry(entry.name, entry.host, entry.port, entry.description)
    }
}
