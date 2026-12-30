package com.lumen.launcher.mods

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Regression tests for CurseForge key precedence and redaction. */
class CurseForgeApiKeyTest {

    @Test
    fun `environment names keep their order`() {
        assertEquals("cf-env", curseForgeApiKey(mapOf("LUMEN_CF_API_KEY" to " cf-env ")))
        assertEquals("share-env", curseForgeApiKey(mapOf("CURSEFORGE_API_KEY" to "share-env")))
        assertEquals(
            "cf",
            curseForgeApiKey(
                mapOf(
                    "LUMEN_CF_API_KEY" to "cf",
                    "CURSEFORGE_API_KEY" to "share",
                ),
            ),
        )
    }

    @Test
    fun `blank values never shadow the next source`() {
        assertNull(curseForgeApiKey(emptyMap(), bundledKey = ""))
        assertNull(
            curseForgeApiKey(mapOf("LUMEN_CF_API_KEY" to "   ", "CURSEFORGE_API_KEY" to ""), bundledKey = ""),
        )
        assertEquals(
            "share",
            curseForgeApiKey(
                mapOf("LUMEN_CF_API_KEY" to "  ", "CURSEFORGE_API_KEY" to " share "),
            ),
        )
    }

    @Test
    fun `environment beats user key which beats bundled key`() {
        val env = mapOf("LUMEN_CF_API_KEY" to "env-key")
        assertEquals("env-key", curseForgeApiKey(env, "user-key", "bundled-key"))
        assertEquals("user-key", curseForgeApiKey(emptyMap(), " user-key ", "bundled-key"))
        assertEquals("bundled-key", curseForgeApiKey(emptyMap(), "  ", "bundled-key"))
    }

    @Test
    fun `source matches the winning key and redacted toString never prints it`() {
        val secret = "super-secret-key"
        val resolved = resolveCurseForgeKey(
            environment = emptyMap(),
            userKey = secret,
            bundledKey = "bundled",
        )
        assertEquals(CurseForgeKeySource.USER, resolved.source)
        assertTrue(resolved.present)
        assertTrue(!resolved.toString().contains(secret))
        assertEquals(CurseForgeKeySource.BUNDLED, resolveCurseForgeKey(emptyMap(), null, "b").source)
        assertEquals(CurseForgeKeySource.NONE, resolveCurseForgeKey(emptyMap(), null, "").source)
    }
}
