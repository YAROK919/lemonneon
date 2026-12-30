package com.lumen.launcher.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.lumen.launcher.util.LumenException

/** Maven coordinate parsing and rendering — the launcher's library identity. */
class MavenCoordinatesTest {

    @Test
    fun `plain coordinate parses into its parts`() {
        val c = MavenCoordinates.parse("org.lwjgl:lwjgl:3.3.1")!!
        assertEquals("org.lwjgl", c.group)
        assertEquals("lwjgl", c.artifact)
        assertEquals("3.3.1", c.version)
        assertNull(c.classifier)
        assertEquals("jar", c.extension)
    }

    @Test
    fun `artifact path replaces dots with slashes and appends the file name`() {
        val c = MavenCoordinates.parse("org.lwjgl:lwjgl:3.3.1")!!
        assertEquals("org/lwjgl/lwjgl/3.3.1/lwjgl-3.3.1.jar", c.artifactPath())
    }

    @Test
    fun `classifier appears in both the path and the identity`() {
        val c = MavenCoordinates.parse("org.lwjgl:lwjgl:3.3.1:natives-windows")!!
        assertEquals("natives-windows", c.classifier)
        assertEquals(
            "org/lwjgl/lwjgl/3.3.1/lwjgl-3.3.1-natives-windows.jar",
            c.artifactPath(),
        )
        assertEquals("org.lwjgl:lwjgl:3.3.1:natives-windows", c.id)
    }

    @Test
    fun `at suffix changes the extension`() {
        val c = MavenCoordinates.parse("net.minecraftforge:forge:1.20.1-47.2.0@zip")!!
        assertEquals("zip", c.extension)
        assertEquals("net/minecraftforge/forge/1.20.1-47.2.0/forge-1.20.1-47.2.0.zip", c.artifactPath())
    }

    @Test
    fun `ext and classifier combine`() {
        val c = MavenCoordinates.parse("com.example:thing:1.0:win@dll")!!
        assertEquals("dll", c.extension)
        assertEquals("win", c.classifier)
        assertEquals("com/example/thing/1.0/thing-1.0-win.dll", c.artifactPath())
    }

    @Test
    fun `identity ignores the extension but keeps the classifier`() {
        val jar = MavenCoordinates.parse("a.b:c:1:windows")!!
        val zip = MavenCoordinates.parse("a.b:c:1:windows@zip")!!
        assertEquals(jar.id, zip.id)
    }

    @Test
    fun `an empty classifier segment is treated as absent`() {
        val c = MavenCoordinates.parse("a.b:c:1:")!!
        assertNull(c.classifier)
        assertEquals("a.b:c:1", c.id)
    }

    @Test
    fun `coordinates with fewer than three parts are rejected`() {
        assertNull(MavenCoordinates.parse("just-a-name"))
        assertNull(MavenCoordinates.parse("group:artifact"))
        assertNull(MavenCoordinates.parse(""))
    }

    @Test
    fun `surrounding whitespace is trimmed`() {
        val c = MavenCoordinates.parse("  org.lwjgl:lwjgl:3.3.1  ")!!
        assertEquals("3.3.1", c.version)
    }

    @Test
    fun `a library without a valid coordinate has none`() {
        assertNull(Library(name = "nonsense").coordinates)
        assertEquals("org.ow2.asm:asm:9.6", Library(name = "org.ow2.asm:asm:9.6").coordinates?.id)
    }
}

/**
 * Loader overlay merging: the child wins where it speaks, the parent fills the rest, and the
 * library set is a union keyed by coordinate so a loader can replace a vanilla library.
 */
class VersionMergerTest {

    private fun parent() = MinecraftVersion(
        id = "1.21.1",
        type = "release",
        mainClass = "net.minecraft.client.main.Main",
        arguments = VersionArguments(
            game = listOf(ArgumentValue(value = "--version")),
            jvm = listOf(ArgumentValue(value = "-Dparent.flag=1")),
        ),
        assetIndex = AssetIndexRef(id = "21", url = "https://example.invalid/21.json"),
        assets = "21",
        downloads = VersionDownloads(client = DownloadRef(sha1 = "aa", size = 10, url = "https://example.invalid/client.jar")),
        libraries = listOf(
            Library(name = "org.lwjgl:lwjgl:3.3.1"),
            Library(name = "com.mojang:brigadier:1.0.18"),
        ),
        javaVersion = JavaVersionRef(majorVersion = 21),
        time = "2024-08-01T00:00:00+00:00",
        releaseTime = "2024-08-01T00:00:00+00:00",
        complianceLevel = 1,
    )

    private fun child(inheritsFrom: String = "1.21.1") = MinecraftVersion(
        id = "fabric-loader-0.16.9-1.21.1",
        inheritsFrom = inheritsFrom,
        mainClass = "net.fabricmc.loader.impl.launch.knot.KnotClient",
        arguments = VersionArguments(
            game = emptyList(),
            jvm = listOf(ArgumentValue(value = "-DFabricMcEmu=net.minecraft.client.main.Main")),
        ),
        libraries = listOf(
            // Replaces the vanilla LWJGL entry (same id).
            Library(name = "org.lwjgl:lwjgl:3.3.1"),
            Library(name = "net.fabricmc:fabric-loader:0.16.9"),
        ),
        javaVersion = JavaVersionRef(majorVersion = 21),
    )

    @Test
    fun `overlay id and main class win`() {
        val merged = VersionMerger.merge(parent(), child())
        assertEquals("fabric-loader-0.16.9-1.21.1", merged.id)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", merged.mainClass)
        assertNull(merged.inheritsFrom, "a merged version no longer inherits")
    }

    @Test
    fun `parent fields fill everything the overlay omits`() {
        val merged = VersionMerger.merge(parent(), child())
        assertEquals("21", merged.assets)
        assertEquals("21", merged.assetIndex?.id)
        assertEquals(21, merged.javaVersion?.majorVersion)
        assertEquals(1, merged.complianceLevel)
        assertEquals("aa", merged.downloads.client?.sha1)
        assertEquals("release", merged.type)
    }

    @Test
    fun `arguments concatenate with the parent first`() {
        val merged = VersionMerger.merge(parent(), child())
        assertEquals(
            listOf("--version"),
            merged.arguments?.game?.map { it.value },
        )
        assertEquals(
            listOf("-Dparent.flag=1", "-DFabricMcEmu=net.minecraft.client.main.Main"),
            merged.arguments?.jvm?.map { it.value },
        )
    }

    @Test
    fun `libraries are united and keyed by coordinate`() {
        val merged = VersionMerger.merge(parent(), child())
        val ids = merged.libraries.mapNotNull { it.coordinates?.id }
        assertEquals(listOf("org.lwjgl:lwjgl:3.3.1", "com.mojang:brigadier:1.0.18", "net.fabricmc:fabric-loader:0.16.9"), ids)
    }

    @Test
    fun `a conflicting parent id is refused`() {
        val error = assertThrows(LumenException::class.java) {
            VersionMerger.merge(parent(), child(inheritsFrom = "1.20.1"))
        }
        assertTrue(error.userMessage.contains("1.20.1"))
    }

    @Test
    fun `a child with no inheritsFrom still merges`() {
        val merged = VersionMerger.merge(parent(), child().copy(inheritsFrom = null))
        assertEquals("fabric-loader-0.16.9-1.21.1", merged.id)
    }

    @Test
    fun `needsInheritance is true only for an overlay`() {
        assertTrue(VersionMerger.needsInheritance(child()))
        assertTrue(VersionMerger.needsInheritance(parent().copy(inheritsFrom = "1.20.1")))
    }

    @Test
    fun `a plain version needs no inheritance`() {
        assertTrue(!VersionMerger.needsInheritance(parent()))
        assertTrue(!VersionMerger.needsInheritance(parent().copy(inheritsFrom = "  ")))
    }

    @Test
    fun `a legacy parent string is inherited when the child has no arguments`() {
        val legacyParent = parent().copy(
            minecraftArguments = "--username \${auth_player_name}",
            arguments = null,
        )
        val overlay = child().copy(arguments = null)
        val merged = VersionMerger.merge(legacyParent, overlay)
        assertEquals("--username \${auth_player_name}", merged.minecraftArguments)
    }

    @Test
    fun `a child that declares arguments does not inherit the legacy string`() {
        val legacyParent = parent().copy(minecraftArguments = "--username x", arguments = null)
        val merged = VersionMerger.merge(legacyParent, child())
        assertNull(merged.minecraftArguments)
    }
}