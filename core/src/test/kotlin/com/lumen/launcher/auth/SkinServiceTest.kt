package com.lumen.launcher.auth

import io.ktor.client.HttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import javax.imageio.ImageIO

class SkinServiceTest {

    @Test
    fun `accepts 64x64 and 64x32 png skins`() {
        val modern = SkinService.validatePng(makePng(64, 64))
        assertTrue(modern.valid)
        assertEquals(64, modern.width)
        assertEquals(64, modern.height)

        val legacy = SkinService.validatePng(makePng(64, 32))
        assertTrue(legacy.valid)
        assertEquals(64, legacy.width)
        assertEquals(32, legacy.height)
    }

    @Test
    fun `rejects wrong dimensions, non-png bytes and oversized files`() {
        val wrongSize = SkinService.validatePng(makePng(128, 128))
        assertFalse(wrongSize.valid)
        assertTrue(wrongSize.error?.contains("128x128") == true)

        val notPng = SkinService.validatePng("not a png".toByteArray())
        assertFalse(notPng.valid)

        val oversized = SkinService.validatePng(ByteArray(SkinService.MAX_SKIN_BYTES + 1))
        assertFalse(oversized.valid)
    }

    @Test
    fun `parses minecraft profile skins and capes`() {
        val service = SkinService(HttpClient())
        val profile = service.parseProfile(
            """
            {
              "id": "069a79f444e94726a5befca90e38aaf5",
              "name": "Notch",
              "skins": [
                {
                  "id": "skin-1",
                  "state": "ACTIVE",
                  "url": "skin-texture-ref",
                  "variant": "SLIM"
                }
              ],
              "capes": [
                {
                  "id": "cape-1",
                  "state": "ACTIVE",
                  "url": "cape-texture-ref",
                  "alias": "Migrator"
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals("069a79f444e94726a5befca90e38aaf5", profile.uuid)
        assertEquals("Notch", profile.name)
        assertEquals(1, profile.skins.size)
        assertEquals("SLIM", profile.skins.first().variant)
        assertEquals(1, profile.capes.size)
        assertEquals("Migrator", profile.capes.first().alias)
    }

    @Test
    fun `saves loads and clears local offline skin atomically in skins dir`(@TempDir tempDir: Path) {
        val skinsDir = tempDir.resolve("skins")
        val service = SkinService(HttpClient(), cacheDir = tempDir.resolve("cache"), skinsDir = skinsDir)
        val png = makePng(64, 64)

        val saved = service.saveLocalSkin("offline_alice", png, SkinVariant.SLIM)
        assertTrue(Files.isRegularFile(saved.skinPath))
        assertTrue(saved.skinPath.startsWith(skinsDir))
        assertTrue(saved.isLocalOverride)
        assertEquals(SkinVariant.SLIM, saved.variant)

        val loaded = service.loadLocalSkin("offline_alice")
        assertNotNull(loaded)
        assertEquals(SkinVariant.SLIM, loaded!!.variant)

        assertTrue(service.clearLocalSkin("offline_alice"))
        assertNull(service.loadLocalSkin("offline_alice"))
    }

    @Test
    fun `decodes mojang sessionserver base64 textures and elyby textures`() {
        val service = SkinService(HttpClient())
        val inner = """{"textures":{"SKIN":{"url":"https://textures.minecraft.net/texture/abc","metadata":{"model":"slim"}},"CAPE":{"url":"https://textures.minecraft.net/texture/cape"}}}"""
        val encoded = Base64.getEncoder().encodeToString(inner.toByteArray(StandardCharsets.UTF_8))
        val sessionBody = """{"id":"069a79f444e94726a5befca90e38aaf5","name":"Alex","properties":[{"name":"textures","value":"$encoded"}]}"""

        val mojang = service.parseMojangSessionProfile(sessionBody)
        assertNotNull(mojang)
        assertEquals("https://textures.minecraft.net/texture/abc", mojang!!.skinUrl)
        assertEquals(SkinVariant.SLIM, mojang.variant)
        assertEquals("https://textures.minecraft.net/texture/cape", mojang.capeUrl)

        val elyBody = """{"SKIN":{"url":"https://ely.by/storage/skins/player.png"},"CAPE":{"url":"https://ely.by/storage/capes/cape.png"}}"""
        val ely = service.parseElyByTextures(elyBody)
        assertNotNull(ely)
        assertEquals("https://ely.by/storage/skins/player.png", ely!!.skinUrl)
        assertEquals(SkinVariant.CLASSIC, ely.variant)
        assertEquals("https://ely.by/storage/capes/cape.png", ely.capeUrl)
    }

    private fun makePng(width: Int, height: Int): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }
}
