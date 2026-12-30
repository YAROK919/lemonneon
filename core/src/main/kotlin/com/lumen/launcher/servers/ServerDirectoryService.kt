package com.lumen.launcher.servers

import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Live Minecraft server catalog and search.
 *
 * Why HTML parsing instead of a JSON API: the public JSON catalog endpoints that do not sit
 * behind Cloudflare were either 451/403 or had no unauthenticated listing route, while
 * `minecraftservers.org/index/{page}` and `mclist.io/?page={page}` return structured listings with
 * HTTP 200 (195 and 222 unique addresses across ten pages respectively). The status endpoint
 * `api.mcsrvstat.us` supplies the live players/version/MOTD fallback.
 * All traffic goes through the single [HttpClient] registered in `ServiceRegistry`.
 */
class ServerDirectoryService(
    private val client: HttpClient,
    private val json: Json,
    private val cache: ServerCatalogCache = ServerCatalogCache(AppPaths.cache.resolve("server-catalog.json"), json),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val log = Log.get("ServerDirectoryService")

    /** 20 minutes, inside the requested 15–30 minute TTL window. */
    private val cacheTtlMillis = 20L * 60L * 1000L
    private val detailsCache = ConcurrentHashMap<String, MinecraftServersParser.Details>()

    @Volatile
    private var catalog: List<DirectoryServer> = emptyList()
    @Volatile
    private var catalogSource: String = "fallback"

    /** Current catalog, loading it from the atomic cache or the live index on first use. */
    suspend fun catalog(): List<DirectoryServer> {
        if (catalog.isNotEmpty()) return catalog
        return loadCatalog()
    }

    fun cachedCatalog(): List<DirectoryServer> = catalog
    fun catalogSource(): String = catalogSource

    /**
     * Load the catalog from cache when fresh, otherwise fetch up to [pages] index pages.
     * Any network or parse failure degrades to the freshest stale cache and then to [FallbackServers].
     */
    suspend fun loadCatalog(forceRefresh: Boolean = false, pages: Int = DEFAULT_PAGES): List<DirectoryServer> =
        withContext(Dispatchers.IO) {
            val fresh = if (forceRefresh) null else cache.load()?.takeIf {
                it.entries.isNotEmpty() && clock() - it.fetchedAt in 0..cacheTtlMillis
            }
            if (fresh != null) {
                catalog = fresh.entries
                catalogSource = fresh.source
                return@withContext fresh.entries
            }

            val fetched = runCatching { fetchIndex(pages) }.getOrNull()
            if (!fetched.isNullOrEmpty()) {
                val snapshot = ServerCatalogSnapshot(clock(), CATALOG_SOURCE, fetched)
                cache.save(snapshot)
                catalog = fetched
                catalogSource = snapshot.source
                return@withContext fetched
            }

            val stale = cache.load()?.entries.orEmpty()
            if (stale.isNotEmpty()) {
                catalog = stale
                catalogSource = "cache"
                return@withContext stale
            }

            catalog = FallbackServers.entries
            catalogSource = "fallback"
            catalog
        }

    /** Ping one address directly, enriching with `api.mcsrvstat.us` when SLP fails. */
    suspend fun pingDirectAddress(address: ServerAddress, timeoutMs: Int = 4_000): ServerSearchResult {
        val status = withContext(Dispatchers.IO) {
            runCatching { ServerPing.pingBlocking(address.host, address.port, timeoutMs) }.getOrNull()
                ?: runCatching { McsrvStatStatus.fetch(client, json, address) }.getOrNull()
        }
        // A direct address must ping immediately; loading the full index here would add
        // dozens of HTTP round trips before the user sees the server's status.
        val known = cachedCatalog().firstOrNull { it.key == address.key }
        val details = known?.sourceId?.let { detailsFor(it) }
        return ServerSearchResult(
            name = known?.name ?: address.host,
            host = address.host,
            port = address.port,
            description = details?.description ?: known?.description.orEmpty(),
            version = status?.versionName ?: details?.version ?: known?.version,
            tags = details?.tags ?: known?.tags.orEmpty(),
            status = status,
            source = "direct",
            sourceId = known?.sourceId,
            iconUrl = known?.iconUrl,
        )
    }

    /** Convenience overload for raw user input that may or may not be an address. */
    suspend fun pingDirectAddress(raw: String, timeoutMs: Int = 4_000): ServerSearchResult? =
        ServerQuery.parseAddress(raw)?.let { pingDirectAddress(it, timeoutMs) }

    /**
     * Search the entire catalog by name, address, version or tag/mode, with no 10-row cap.
     *
     * For address queries the exact host is pinged immediately. For text queries the matching
     * rows are ranked by their catalog player counts, and the top [LIVE_PING_LIMIT] are pinged
     * in parallel with a bounded semaphore so a slow server cannot stall the search.
     */
    suspend fun searchServers(
        query: String,
        sort: ServerSort = ServerSort.PLAYERS,
        livePing: Boolean = true,
    ): List<ServerSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val address = ServerQuery.parseAddress(trimmed)
        if (address != null) return@withContext listOf(pingDirectAddress(address))

        var entries = catalog()
        val terms = trimmed.lowercase().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        var matched = if (terms.isEmpty()) {
            entries
        } else {
            entries.filter { entry ->
                val haystack = buildList {
                    add(entry.name.lowercase())
                    add(entry.host.lowercase())
                    entry.version?.lowercase()?.let(::add)
                    entry.tags.forEach { add(it.lowercase()) }
                    add(entry.description.lowercase())
                }
                terms.all { term -> haystack.any { it.contains(term) } }
            }
        }

        // The snapshot covers the most popular listings; a live filter query brings in niche
        // modes and versions that are not on the first pages of either index.
        if (terms.isNotEmpty() && matched.size < LIVE_SEARCH_THRESHOLD) {
            val live = runCatching { fetchFiltered(terms) }.getOrNull().orEmpty()
            if (live.isNotEmpty()) {
                val known = entries.associateBy { it.key }.toMutableMap()
                live.forEach { entry -> known.putIfAbsent(entry.key, entry) }
                entries = known.values.toList()
                catalog = entries
                matched = entries.filter { entry ->
                    val haystack = buildList {
                        add(entry.name.lowercase())
                        add(entry.host.lowercase())
                        entry.version?.lowercase()?.let(::add)
                        entry.tags.forEach { add(it.lowercase()) }
                        add(entry.description.lowercase())
                    }
                    terms.all { term -> haystack.any { it.contains(term) } }
                }
            }
        }

        val ranked = matched.sortedWith(
            compareByDescending<DirectoryServer> { it.playersOnline }
                .thenBy { it.name.lowercase() },
        )
        val toPing = if (livePing) ranked.take(LIVE_PING_LIMIT) else emptyList()
        val statuses = coroutineScope {
            val gate = Semaphore(LIVE_PING_PARALLELISM)
            toPing.map { entry ->
                async {
                    gate.withPermit {
                        entry.key to runCatching {
                            ServerPing.pingBlocking(entry.host, entry.port, PING_TIMEOUT_MS)
                        }.getOrNull()
                    }
                }
            }.awaitAll().toMap()
        }

        val results = ranked.map { entry ->
            ServerSearchResult(
                name = entry.name,
                host = entry.host,
                port = entry.port,
                description = entry.description,
                version = entry.version,
                tags = entry.tags,
                status = statuses[entry.key],
                source = catalogSource,
                sourceId = entry.sourceId,
                iconUrl = entry.iconUrl,
            )
        }
        sortResults(results, sort)
    }

    private fun sortResults(results: List<ServerSearchResult>, sort: ServerSort): List<ServerSearchResult> =
        when (sort) {
            ServerSort.PLAYERS -> results.sortedWith(
                compareByDescending<ServerSearchResult> { it.playersOnline }
                    .thenBy { it.latencyMs }
                    .thenBy { it.name.lowercase() },
            )
            ServerSort.PING -> results.sortedWith(
                compareBy<ServerSearchResult> { if (it.online) it.latencyMs else Long.MAX_VALUE }
                    .thenByDescending { it.playersOnline }
                    .thenBy { it.name.lowercase() },
            )
            ServerSort.NAME -> results.sortedBy { it.name.lowercase() }
        }

    /** Fetch extra version/tags/description from one detail page, cached for the session. */
    suspend fun detailsFor(sourceId: String): MinecraftServersParser.Details? = withContext(Dispatchers.IO) {
        detailsCache.getOrPut(sourceId) {
            val body = runCatching {
                client.get("https://minecraftservers.org/server/$sourceId").bodyAsText()
            }.getOrNull() ?: return@getOrPut MinecraftServersParser.Details(null, emptyList(), "")
            MinecraftServersParser.parseDetails(body)
        }
    }

    /**
     * Fetch both indexes through the shared client and merge by `host:port`, keeping the richer
     * row so tags, versions and descriptions survive deduplication.
     */
    private suspend fun fetchIndex(pages: Int): List<DirectoryServer> = coroutineScope {
        val gate = Semaphore(6)
        val requests = (1..pages).flatMap { page ->
            listOf(
                "https://minecraftservers.org/index/$page" to IndexKind.MINECRAFTSERVERS,
                "https://mclist.io/?page=$page" to IndexKind.MCLIST,
            )
        }
        val rows = requests.map { (url, kind) ->
            async {
                gate.withPermit {
                    runCatching { client.get(url).bodyAsText() }
                        .getOrNull()
                        ?.let { body ->
                            when (kind) {
                                IndexKind.MINECRAFTSERVERS -> MinecraftServersParser.parseListings(body)
                                IndexKind.MCLIST -> MclistParser.parseCards(body)
                            }
                        }.orEmpty()
                }
            }
        }.awaitAll().flatten()
        mergeServers(rows)
    }

    /** Query the live category/version filters when the cached snapshot has few matches. */
    private suspend fun fetchFiltered(terms: List<String>): List<DirectoryServer> {
        val urls = ArrayList<Pair<String, IndexKind>>()
        for (term in terms.take(2)) {
            val encoded = java.net.URLEncoder.encode(term, "UTF-8")
            urls += "https://mclist.io/?tag=$encoded" to IndexKind.MCLIST
            urls += "https://mclist.io/?version=$encoded" to IndexKind.MCLIST
            urls += "https://minecraftservers.org/type/$encoded" to IndexKind.MINECRAFTSERVERS
            urls += "https://minecraftservers.org/version/$encoded" to IndexKind.MINECRAFTSERVERS
        }
        val rows = coroutineScope {
            val gate = Semaphore(4)
            urls.map { (url, kind) ->
                async {
                    gate.withPermit {
                        runCatching { client.get(url).bodyAsText() }
                            .getOrNull()
                            ?.let { body ->
                                when (kind) {
                                    IndexKind.MINECRAFTSERVERS -> MinecraftServersParser.parseListings(body)
                                    IndexKind.MCLIST -> MclistParser.parseCards(body)
                                }
                            }.orEmpty()
                    }
                }
            }.awaitAll().flatten()
        }
        return mergeServers(rows)
    }

    private fun mergeServers(rows: List<DirectoryServer>): List<DirectoryServer> =
        rows.groupingBy { it.key }.aggregate { _, current: DirectoryServer?, incoming, _ ->
            when {
                current == null -> incoming
                richness(incoming) > richness(current) -> incoming
                else -> current
            }
        }.values.toList()

    private fun richness(entry: DirectoryServer): Int =
        entry.playersOnline + entry.tags.size * 10 + (if (entry.version != null) 50 else 0) +
            (if (entry.description.isNotBlank()) 50 else 0)

    private enum class IndexKind { MINECRAFTSERVERS, MCLIST }

    companion object {
        const val DEFAULT_PAGES = 10
        const val CATALOG_SOURCE = "minecraftservers.org + mclist.io"
        private const val LIVE_SEARCH_THRESHOLD = 10
        private const val LIVE_PING_LIMIT = 24
        private const val LIVE_PING_PARALLELISM = 6
        private const val PING_TIMEOUT_MS = 4_000
    }
}
