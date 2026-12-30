package com.lumen.launcher.instances

import com.lumen.launcher.mods.LoaderKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** JVM argument encoding and instance-name slugs. */
class InstanceModelsTest {

    @Test
    fun `jvm args round-trip as a json array`() {
        val args = listOf("-Xss2M", "-Djava.rmi.server.hostname=localhost", "-XX:+UseZGC")
        assertEquals(args, decodeJvmArgs(encodeJvmArgs(args)))
    }

    @Test
    fun `an empty array decodes to nothing`() {
        assertEquals(emptyList<String>(), decodeJvmArgs(encodeJvmArgs(emptyList())))
    }

    @Test
    fun `arguments containing quotes and backslashes survive`() {
        val args = listOf("-Dfabric.addMods=\"/a/b.jar\"", "-Ddir=C:\\tmp\\x")
        assertEquals(args, decodeJvmArgs(encodeJvmArgs(args)))
    }

    @Test
    fun `a legacy space separated column still decodes`() {
        assertEquals(listOf("-Xmx1G", "-Dfoo=bar"), decodeJvmArgs("-Xmx1G -Dfoo=bar"))
        assertEquals(listOf("-Xmx1G", "-Dfoo=bar"), decodeJvmArgs("-Xmx1G\n-Dfoo=bar"))
    }

    @Test
    fun `null and blank columns decode to nothing`() {
        assertEquals(emptyList<String>(), decodeJvmArgs(null))
        assertEquals(emptyList<String>(), decodeJvmArgs("   "))
    }

    @Test
    fun `a row maps to the in-memory model`() {
        val row = com.lumen.launcher.db.InstanceRow(
            id = 7,
            name = "Fabric 1.21.1",
            gameDir = "C:\\lumen\\instances\\fabric-1-21-1",
            versionId = "fabric-loader-0.16.9-1.21.1",
            loaderId = null,
            loaderKind = "FABRIC",
            loaderVersion = "0.16.9",
            memoryMb = 6144,
            jvmArgs = encodeJvmArgs(listOf("-Xss2M")),
            windowWidth = 1920,
            windowHeight = 1080,
            javaPath = "C:\\lumen\\runtime\\java-21\\bin\\javaw.exe",
            accountUuid = "0".repeat(32),
            offlineNickname = null,
            iconPath = null,
            createdAt = 1_600_000_000_000,
            lastPlayedAt = 1_700_000_000_000,
            sortOrder = 0,
        )
        val instance = row.toInstance()
        assertEquals(7L, instance.id)
        assertEquals("Fabric 1.21.1", instance.name)
        assertEquals(LoaderKind.FABRIC, instance.loaderKind)
        assertEquals(6144, instance.memoryMb)
        assertEquals(listOf("-Xss2M"), instance.jvmArgs)
        assertEquals(1920, instance.windowWidth)
        assertTrue(instance.javaPath!!.toString().contains("java-21"))
    }

    @Test
    fun `a null loader kind maps to a null loader`() {
        val row = com.lumen.launcher.db.InstanceRow(
            id = 1,
            name = "Vanilla",
            gameDir = "C:\\x",
            versionId = "1.21.1",
            loaderId = null,
            loaderKind = null,
            loaderVersion = null,
            memoryMb = 4096,
            jvmArgs = null,
            windowWidth = null,
            windowHeight = null,
            javaPath = null,
            accountUuid = null,
            offlineNickname = "Steve",
            iconPath = null,
            createdAt = 0,
            lastPlayedAt = null,
            sortOrder = 0,
        )
        val instance = row.toInstance()
        assertNull(instance.loaderKind)
        assertNull(instance.javaPath)
        assertEquals(emptyList<String>(), instance.jvmArgs)
        assertEquals("Steve", instance.offlineNickname)
    }

    @Test
    fun `loader kinds round-trip through their stored tokens`() {
        LoaderKind.entries.forEach { kind ->
            assertEquals(kind, LoaderKind.fromStored(kind.name))
            assertEquals(kind, com.lumen.launcher.mods.LoaderKind.fromApiToken(kind.apiToken))
        }
        assertNull(LoaderKind.fromStored("garbage"))
        assertNull(LoaderKind.fromStored(null))
        assertNull(LoaderKind.fromApiToken("nope"))
        assertEquals("Fabric", LoaderKind.FABRIC.displayName)
    }
}