package com.lumen.launcher.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Channel classification and manifest lookups — pure, so no network is involved. */
class VersionChannelTest {

    private fun entry(id: String, type: String) = VersionEntry(id = id, type = type, url = "https://example.invalid/$id.json")

    @Test
    fun `mojang types map to channels`() {
        assertEquals(VersionChannel.RELEASE, VersionChannel.fromMojangType("release"))
        assertEquals(VersionChannel.SNAPSHOT, VersionChannel.fromMojangType("snapshot"))
        assertEquals(VersionChannel.OLD_BETA, VersionChannel.fromMojangType("old_beta"))
        assertEquals(VersionChannel.OLD_ALPHA, VersionChannel.fromMojangType("old_alpha"))
    }

    @Test
    fun `an unknown type falls back to release`() {
        assertEquals(VersionChannel.RELEASE, VersionChannel.fromMojangType("something-new"))
    }

    @Test
    fun `only release and snapshot are offered in the picker`() {
        assertEquals(listOf(VersionChannel.RELEASE, VersionChannel.SNAPSHOT), VersionChannel.selectable)
    }

    @Test
    fun `an entry reports its own channel`() {
        assertEquals(VersionChannel.SNAPSHOT, entry("24w14a", "snapshot").channel)
        assertEquals(VersionChannel.OLD_ALPHA, entry("a1.2.6", "old_alpha").channel)
    }

    @Test
    fun `a missing type is treated as a release`() {
        assertEquals(VersionChannel.RELEASE, MinecraftVersion(id = "x").channel)
    }

    @Test
    fun `a manifest parses latest pins and keeps order`() {
        val json = """
            {
              "latest": {"release": "1.21.1", "snapshot": "24w33a"},
              "versions": [
                {"id": "24w33a", "type": "snapshot", "url": "https://example.invalid/s.json"},
                {"id": "1.21.1", "type": "release", "url": "https://example.invalid/r.json", "sha1": "abc"}
              ]
            }
        """.trimIndent()
        val manifest = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(VersionManifest.serializer(), json)

        assertEquals("1.21.1", manifest.latest?.release)
        assertEquals("24w33a", manifest.latest?.snapshot)
        assertEquals(listOf("24w33a", "1.21.1"), manifest.versions.map { it.id })
        assertEquals("abc", manifest.versions[1].sha1)
        assertNull(manifest.versions[0].sha1)
    }

    @Test
    fun `unknown manifest members are ignored`() {
        val json = """
            {"latest":{"release":"1.0","futureField":true},
             "versions":[{"id":"1.0","type":"release","url":"https://x.invalid/1.json","brandNewField":"x"}]}
        """.trimIndent()
        val manifest = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(VersionManifest.serializer(), json)
        assertEquals(1, manifest.versions.size)
    }

    @Test
    fun `a version json with argument unions deserialises both shapes`() {
        val json = """
            {
              "id": "1.21.1",
              "mainClass": "net.minecraft.client.main.Main",
              "arguments": {
                "game": ["--username", {"rules":[{"action":"allow","os":{"name":"windows"}}],"value":"--win"}],
                "jvm": [{"rules":[{"action":"allow"}],"value":["-Da=1","-Db=2"]}]
              }
            }
        """.trimIndent()
        val version = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(MinecraftVersion.serializer(), json)

        assertEquals(2, version.arguments?.game?.size)
        assertEquals("--username", version.arguments?.game?.get(0)?.value)
        assertEquals(listOf("--win"), version.arguments?.game?.get(1)?.values)
        assertEquals(listOf("-Da=1", "-Db=2"), version.arguments?.jvm?.get(0)?.values)
    }
}

/** Version-id sanitisation: ids become directory names, so anything odd must be refused. */
class VersionIdSanitizationTest {

    @Test
    fun `ordinary ids pass`() {
        val ids = listOf("1.21.1", "23w45a", "a1.2.6", "fabric-loader-0.16.9-1.21.1", "1.20.1-pre2", "b1.7.3")
        ids.forEach { id ->
            assertEquals(id, com.lumen.launcher.util.Sanitizers.versionId(id), "should keep: $id")
        }
    }

    @Test
    fun `traversal and separators are refused`() {
        val bad = listOf("../x", "a/b", "a\\b", "", "   ", "x".repeat(97), "a:b", "a\u0000b")
        bad.forEach { id ->
            assertNull(com.lumen.launcher.util.Sanitizers.versionId(id), "should refuse: $id")
        }
    }
}