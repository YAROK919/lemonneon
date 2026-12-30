package com.lumen.launcher.servers

import kotlinx.serialization.Serializable

/** One catalogue row, independent of whether it came from the live index or the fallback. */
@Serializable
data class DirectoryServer(
    val name: String,
    val host: String,
    val port: Int = 25565,
    val description: String = "",
    val version: String? = null,
    val tags: List<String> = emptyList(),
    val playersOnline: Int = 0,
    val playersMax: Int = 0,
    val online: Boolean = true,
    /** Source listing id when available, used to fetch extra details on demand. */
    val sourceId: String? = null,
    /** Icon URL published by the listing, or null when unknown. */
    val iconUrl: String? = null,
) {
    val key: String get() = "$host:$port"
}

/** A live card returned by direct pings or by the catalogue search. */
@Serializable
data class ServerSearchResult(
    val name: String,
    val host: String,
    val port: Int = 25565,
    val description: String = "",
    val version: String? = null,
    val tags: List<String> = emptyList(),
    val status: ServerStatus? = null,
    val source: String = "catalog",
    val sourceId: String? = null,
    val iconUrl: String? = null,
) {
    val key: String get() = "$host:$port"

    val playersOnline: Int get() = status?.playersOnline ?: 0
    val playersMax: Int get() = status?.playersMax ?: 0
    val latencyMs: Long get() = status?.latencyMs ?: Long.MAX_VALUE
    val online: Boolean get() = status?.let { it.playersMax > 0 || it.versionName != null || it.motd.isNotEmpty() } == true
}

/** Sort order exposed to the UI; the ranking is done on live status when available. */
enum class ServerSort {
    PLAYERS,
    PING,
    NAME,
}

/** A catalogue snapshot with the timestamp needed for TTL decisions. */
@Serializable
data class ServerCatalogSnapshot(
    val fetchedAt: Long,
    val source: String,
    val entries: List<DirectoryServer>,
)

/** Parsed address from a user query, or null when the query is a text search. */
data class ServerAddress(val host: String, val port: Int = 25565) {
    val key: String get() = "$host:$port"
}

/** Query classification shared by the search implementation and its unit tests. */
object ServerQuery {
    private val ADDRESS = Regex(
        "^(?:(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}" +
            "|(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}" +
            "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d))(?::(\\d{1,5}))?$",
    )
    /** Strip Minecraft's `minecraft://` scheme and any trailing slash before classifying. */
    fun normalize(query: String): String = query.trim()
        .removePrefix("minecraft://")
        .removePrefix("MC://")
        .trimEnd('/')

    /** IPv4 or a dotted hostname with a valid optional port; plain words are never addresses. */
    fun parseAddress(query: String): ServerAddress? {
        val trimmed = normalize(query)
        if (trimmed.isEmpty() || trimmed.length > 260) return null
        val match = ADDRESS.matchEntire(trimmed) ?: return null
        val portText = match.groupValues.getOrNull(1)
        val port = if (portText.isNullOrEmpty()) 25565 else portText.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val host = trimmed.substringBeforeLast(':')
        return ServerAddress(host.lowercase(), port)
    }

    fun isAddress(query: String): Boolean = parseAddress(query) != null
}
