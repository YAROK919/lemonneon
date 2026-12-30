package com.lumen.launcher.mods

import com.lumen.launcher.downloader.Downloader
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Paths

/** Exercises the real query parameters and response parsing of both catalogue backends. */
class CatalogRepositoryPaginationTest {

    private fun withServer(
        handler: (path: String, query: String, apiKey: String?) -> Pair<Int, String>,
        block: suspend (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val (status, body) = handler(
                exchange.requestURI.path,
                exchange.requestURI.rawQuery.orEmpty(),
                exchange.requestHeaders.getFirst("x-api-key"),
            )
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            runBlocking { block("http://127.0.0.1:${server.address.port}") }
        } finally {
            server.stop(0)
        }
    }

    private fun queryOf(rawQuery: String, name: String): String? =
        rawQuery.split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    @Test
    fun `modrinth sends offset and limit and computes totalPages`() {
        val seen = mutableListOf<String>()
        withServer({ path, query, _ ->
            seen += "$path?$query"
            val offset = queryOf(query, "offset")?.toInt() ?: -1
            val limit = queryOf(query, "limit")?.toInt() ?: -1
            assertEquals("/v2/search", path)
            assertEquals(48, offset)
            assertEquals(24, limit)
            val hits = (0 until 10).joinToString(",") { """{"project_id":"m$it","project_type":"shader"}""" }
            200 to """{"hits":[$hits],"total_hits":82,"offset":$offset,"limit":$limit}"""
        }) { base ->
            HttpClient(OkHttp).use { client ->
                val repo = ModrinthRepository(client, Paths.get("mods"), baseUrl = "$base/v2")
                val page = repo.search("", "1.21.4", null, ModProjectType.SHADER, offset = 48, limit = 24)
                assertEquals(3, page.page)
                assertEquals(48, page.offset)
                assertEquals(24, page.pageSize)
                assertEquals(82, page.totalCount)
                assertEquals(4, page.totalPages)
                assertTrue(page.hasMore)
                assertEquals(10, page.items.size)
                assertEquals(ModProjectType.SHADER, page.items.first().projectType)
                assertEquals(1, seen.size)
            }
        }
    }

    @Test
    fun `curseforge sends index and pageSize and stops at the last page`() {
        val seen = mutableListOf<String>()
        withServer({ path, query, key ->
            seen += "$path?$query"
            val index = queryOf(query, "index")?.toInt() ?: -1
            val pageSize = queryOf(query, "pageSize")?.toInt() ?: -1
            assertEquals("/v1/mods/search", path)
            assertEquals("test-key", key)
            assertEquals(40, index)
            assertEquals(20, pageSize)
            assertEquals("6", queryOf(query, "classId"))
            200 to """{"data":[{"id":1,"name":"Example","classId":6}],"pagination":{"totalCount":45,"index":40,"pageSize":20}}"""
        }) { base ->
            HttpClient(OkHttp).use { client ->
                val repo = CurseForgeRepository(client, "test-key", Paths.get("mods"), baseUrl = "$base/v1")
                val page = repo.search("", "1.21.4", null, ModProjectType.MOD, offset = 40, limit = 20)
                assertEquals(3, page.page)
                assertEquals(40, page.offset)
                assertEquals(20, page.pageSize)
                assertEquals(45, page.totalCount)
                assertEquals(3, page.totalPages)
                assertFalse(page.hasMore)
                assertEquals(1, page.items.size)
                assertEquals("1", page.items.first().id)
                assertEquals(1, seen.size)
            }
        }
    }

    @Test
    fun `unified search degrades to modrinth when curseforge has no key`() {
        withServer({ path, _, _ ->
            assertEquals("/v2/search", path)
            200 to """{"hits":[{"project_id":"m1"}],"total_hits":1,"offset":0,"limit":24}"""
        }) { base ->
            HttpClient(OkHttp).use { client ->
                val catalog = ModCatalog(
                    modrinth = ModrinthRepository(client, Paths.get("mods"), baseUrl = "$base/v2"),
                    curseForge = CurseForgeRepository(client, null, Paths.get("mods"), baseUrl = "$base/v1"),
                )
                val service = ModService(catalog, Downloader(client))
                val page = service.search(
                    query = "", gameVersion = null, loader = null, type = ModProjectType.MOD,
                    source = ModSource.ALL,
                )
                assertEquals(1, page.items.size)
                assertEquals(ModSource.MODRINTH, page.items.first().source)
                assertEquals(1, page.totalCount)
                assertFalse(page.hasMore)
            }
        }
    }
}

