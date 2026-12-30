package com.lumen.launcher.servers

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Extended status from `api.mcsrvstat.us`, used when SLP is blocked.
 *
 * Why both v3 and v2: v3 occasionally reports `online: false` for large networks whose query
 * endpoint is filtered, while v2 answers from the status ping with the same JSON shape.
 */
internal object McsrvStatStatus {

    private val endpoints = listOf("https://api.mcsrvstat.us/3/", "https://api.mcsrvstat.us/2/")

    suspend fun fetch(client: HttpClient, json: Json, address: ServerAddress): ServerStatus? {
        for (endpoint in endpoints) {
            val url = endpoint + address.host + ":" + address.port
            val body = runCatching { client.get(url).bodyAsText() }.getOrNull() ?: continue
            val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: continue
            if (root.bool("online") != true) continue

            val players = root.obj("players")
            val motd = root.obj("motd")
            val clean = motd?.textArray("clean").orEmpty()
            val raw = motd?.textArray("raw").orEmpty()
            val protocol = root.obj("protocol")
            return ServerStatus(
                versionName = root.string("version") ?: protocol?.string("name"),
                protocol = protocol?.int("version"),
                playersOnline = players?.int("online") ?: 0,
                playersMax = players?.int("max") ?: 0,
                samplePlayers = emptyList(),
                motd = clean.joinToString("\n").trim(),
                motdRaw = raw.joinToString("\n").trim(),
                favicon = root.string("icon") ?: root.string("favicon"),
                latencyMs = 0L,
            )
        }
        return null
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.content
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toIntOrNull()
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

    /** v3 returns string arrays; older responses and proxies can return a single string. */
    private fun JsonObject.textArray(key: String): List<String> = when (val element: JsonElement? = this[key]) {
        is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.content }
        is JsonPrimitive -> listOf(element.content)
        else -> emptyList()
    }
}
