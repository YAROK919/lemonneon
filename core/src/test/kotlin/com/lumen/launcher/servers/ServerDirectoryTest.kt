package com.lumen.launcher.servers

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerDirectoryTest {

    @Test
    fun `address queries distinguish hosts from text searches`() {
        assertEquals(ServerAddress("mc.hypixel.net", 25565), ServerQuery.parseAddress("mc.hypixel.net"))
        assertEquals(ServerAddress("play.funtime.su", 25565), ServerQuery.parseAddress("  play.funtime.su  "))
        assertEquals(ServerAddress("1.2.3.4", 25565), ServerQuery.parseAddress("1.2.3.4"))
        assertEquals(ServerAddress("1.2.3.4", 25566), ServerQuery.parseAddress("1.2.3.4:25566"))
        assertEquals(ServerAddress("mc.hypixel.net", 25566), ServerQuery.parseAddress("minecraft://mc.hypixel.net:25566/"))
        assertTrue(ServerQuery.isAddress("org.mc-complex.com"))
        assertTrue(ServerQuery.isAddress("localhost:25565") == false)
    }

    @Test
    fun `text queries are never classified as addresses`() {
        for (query in listOf("anarchy", "bedwars", "skyblock", "выживание", "1.21", "Hypixel", "256.1.1.1", "example.com:99999")) {
            assertNull(ServerQuery.parseAddress(query), "Expected text query: $query")
        }
    }

    @Test
    fun `listing parser extracts unique rows with players and status`() {
        val html = """
            <section class="server-list">
            <div data-id="467177" class="server-listing highlight">
              <div class="d-none d-lg-block">
                <div class="col-md-48 name"><a href="/server/467177">Complex &amp; Gaming</a></div>
                <div class="url">org.mc-complex.com</div>
                <div class="value">6921/6971</div>
                <div class="value online">online</div>
                <img src="https://status.minecraftservers.org/icon/467177.png">
              </div>
              <div class="d-lg-none highlight">
                <div class="url">org.mc-complex.com</div>
              </div>
            </div>
            <div data-id="640721" class="server-listing">
              <div class="d-none d-lg-block">
                <div class="col-md-48 name"><a href="/server/640721">FreshSMP</a></div>
                <div class="url">play.freshsmp.fun</div>
                <div class="value">2508/5000</div>
                <div class="value online">online</div>
              </div>
            </div>
            </section>
        """.trimIndent()
        val parsed = MinecraftServersParser.parseListings(html)
        assertEquals(2, parsed.size)
        assertEquals("Complex & Gaming", parsed[0].name)
        assertEquals("org.mc-complex.com", parsed[0].host)
        assertEquals(6921, parsed[0].playersOnline)
        assertEquals(6971, parsed[0].playersMax)
        assertTrue(parsed[0].online)
        assertEquals("467177", parsed[0].sourceId)
        assertEquals("https://status.minecraftservers.org/icon/467177.png", parsed[0].iconUrl)
        assertEquals("FreshSMP", parsed[1].name)
    }

    @Test
    fun `detail parser extracts version tags and description`() {
        val html = """
            <div class="row"><div>Version</div><div><a href="/version/26.4.1" class="button">26.4.1</a></div></div>
            <div class="row tags"><div class="buttons"><a class="button" href="/type/skyblock">Skyblock</a><a class="button" href="/type/smp">SMP</a></div></div>
            <p class="desc">Public SMP &amp; survival<br />for everyone</p>
        """.trimIndent()
        val details = MinecraftServersParser.parseDetails(html)
        assertEquals("26.4.1", details.version)
        assertEquals(listOf("Skyblock", "SMP"), details.tags)
        assertTrue(details.description.contains("Public SMP & survival"))
    }

    @Test
    fun `mclist parser extracts cards with version tags and source id`() {
        val html = """
            <div class="card mclist-servercard" itemscope itemtype="https://schema.org/GameServer">
              <meta itemprop="serverStatus" content="Online">
              <meta itemprop="playersOnline" content="1028">
              <a href="/server/80117-mc-welloby-com">
                <h5 class="card-title mclist-servercard-title" itemprop="name">Welloby &amp; Co</h5>
                <div class="mclist-servercard-badges">
                  <span class="badge mclist-badge-tag">#anarchy</span>
                  <span class="badge mclist-badge-tag">#survival</span>
                </div>
                <p class="card-text mclist-servercard-motd" itemprop="description">
                  Land Claiming &amp; Custom Enchants
                </p>
              </a>
              <div class="mclist-servercard-footer">
                <input class="mclist-servercard-ip" type="text" value="mc.welloby.com:25566">
                <span class="mclist-servercard-version">Minecraft 26.4</span>
              </div>
            </div>
            <div class="card mclist-servercard" itemscope itemtype="https://schema.org/GameServer">
              <meta itemprop="serverStatus" content="Offline">
              <meta itemprop="playersOnline" content="0">
              <a href="/server/12345-play-example-com"><h5 class="card-title mclist-servercard-title" itemprop="name">Example</h5></a>
              <input class="mclist-servercard-ip" type="text" value="play.example.com">
            </div>
        """.trimIndent()
        val parsed = MclistParser.parseCards(html)
        assertEquals(2, parsed.size)
        assertEquals("Welloby & Co", parsed[0].name)
        assertEquals("mc.welloby.com", parsed[0].host)
        assertEquals(25566, parsed[0].port)
        assertEquals("26.4", parsed[0].version)
        assertEquals(listOf("anarchy", "survival"), parsed[0].tags)
        assertEquals(1028, parsed[0].playersOnline)
        assertTrue(parsed[0].online)
        assertEquals("80117", parsed[0].sourceId)
        assertTrue(parsed[0].description.contains("Custom Enchants"))
        assertFalse(parsed[1].online)
        assertNull(parsed[1].version)
    }

    @Test
    fun `cache honors TTL and uses atomic part replacement`(@TempDir dir: Path) {
        val file = dir.resolve("nested").resolve("catalog.json")
        var now = 1_000_000L
        val cache = ServerCatalogCache(file, Json { ignoreUnknownKeys = true }, clock = { now })
        val snapshot = ServerCatalogSnapshot(now, "test", listOf(FallbackServers.entries.first()))
        assertNull(cache.load())
        assertFalse(cache.isFresh(20L * 60L * 1000L))

        cache.save(snapshot)
        assertNotNull(cache.load())
        assertEquals(1, cache.load()?.entries?.size)
        assertTrue(cache.isFresh(20L * 60L * 1000L))
        assertFalse(java.nio.file.Files.exists(dir.resolve("nested").resolve("catalog.json.part")))

        now += 21L * 60L * 1000L
        assertFalse(cache.isFresh(20L * 60L * 1000L))
    }

    @Test
    fun `fallback catalog has at least thirty verified live addresses`() {
        assertTrue(FallbackServers.entries.size >= 30)
        assertEquals(FallbackServers.entries.size, FallbackServers.entries.distinctBy { it.key }.size)
        assertTrue(PublicServers.entries.size >= 30)
    }
}
