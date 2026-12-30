package com.lumen.launcher.screenshots

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import javax.imageio.ImageIO

class ScreenshotServiceTest {

    @Test
    fun `listScreenshots filters image files and sorts newest first`(@TempDir dir: Path) {
        val shots = Files.createDirectories(dir.resolve("screenshots"))
        val older = shots.resolve("older.png")
        val newer = shots.resolve("newer.png")
        val junk = shots.resolve("notes.txt")
        writeSamplePng(older, 100, 100, Color.BLUE)
        writeSamplePng(newer, 100, 100, Color.GREEN)
        Files.writeString(junk, "ignore me")
        Files.setLastModifiedTime(older, FileTime.fromMillis(1_000_000L))
        Files.setLastModifiedTime(newer, FileTime.fromMillis(2_000_000L))

        val service = ScreenshotService(cacheDir = dir.resolve("thumb-cache"))
        val list = service.listScreenshots(dir)
        assertEquals(listOf("newer.png", "older.png"), list.map { it.fileName })
    }

    @Test
    fun `loadOrCreateThumbnailPng downscales and persists atomically in cache`(@TempDir dir: Path) {
        val shots = Files.createDirectories(dir.resolve("screenshots"))
        val file = shots.resolve("wide.png")
        writeSamplePng(file, 800, 450, Color.CYAN)

        val cacheDir = dir.resolve("thumb-cache")
        val service = ScreenshotService(cacheDir = cacheDir)
        val entry = service.listScreenshots(dir).single()
        val pngBytes = service.loadOrCreateThumbnailPng(entry, maxWidth = 320, maxHeight = 180)
        assertNotNull(pngBytes)

        val decoded = ImageIO.read(ByteArrayInputStream(pngBytes))
        assertTrue(decoded.width <= 320)
        assertTrue(decoded.height <= 180)
        assertTrue(Files.isRegularFile(service.thumbnailCachePath(entry)))
    }

    private fun writeSamplePng(path: Path, width: Int, height: Int, color: Color) {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.color = color
            g.fillRect(0, 0, width, height)
        } finally {
            g.dispose()
        }
        Files.newOutputStream(path).use { ImageIO.write(image, "png", it) }
    }
}
