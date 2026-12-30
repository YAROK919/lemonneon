package com.lumen.launcher.ui.effects

import androidx.compose.ui.graphics.asSkiaBitmap
import com.lumen.launcher.ui.theme.BackgroundMode
import com.lumen.launcher.ui.theme.BackgroundScale
import com.lumen.launcher.ui.theme.ThemeConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode

class AnimatedBackdropTest {

    @Test
    fun `frame duration clamps zero and tiny delays to at least 20 ms`() {
        assertEquals(20L, normalizeGifFrameDurationMs(0))
        assertEquals(20L, normalizeGifFrameDurationMs(-5))
        assertEquals(20L, normalizeGifFrameDurationMs(10))
        assertEquals(20L, normalizeGifFrameDurationMs(20))
        assertEquals(80L, normalizeGifFrameDurationMs(80))
    }

    @Test
    fun `default theme enables Christmas tree backdrop and winter decorations`() {
        val config = ThemeConfig()
        assertEquals(BackgroundMode.CHRISTMAS_TREE, config.background)
        assertEquals(BackgroundScale.FILL, config.imageScale)
        assertTrue(config.snowEnabled)
        assertTrue(config.snowCapsEnabled)
        assertTrue(config.santaHatEnabled)
    }

    @Test
    fun `corrupt bytes are rejected cleanly without throwing`() {
        val garbage = "not a real image".toByteArray()
        assertFalse(validateBackdropImageBytes(garbage))
        assertNull(decodeBackdropMediaBytes(garbage))
        assertFalse(validateBackdropImageBytes(ByteArray(0)))
        assertNull(decodeBackdropMediaBytes(ByteArray(0)))
    }

    @Test
    fun `two-frame animated GIF decodes isolated frames with normalized delays`() {
        val gif = buildTwoFrameTestGif(delay1Centis = 0, delay2Centis = 5)
        assertTrue(validateBackdropImageBytes(gif))

        val media = decodeBackdropMediaBytes(gif)
        assertNotNull(media)
        media!!.use { decoded ->
            assertTrue(decoded.isAnimated)
            assertEquals(2, decoded.frameCount)
            assertEquals(4, decoded.firstFrame.width)
            assertEquals(4, decoded.firstFrame.height)

            val animated = decoded as BackdropMedia.PredecodedAnimated
            val frame0 = animated.frameAt(0)
            val frame1 = animated.frameAt(1)

            // Frame 0 had 0 cs -> clamped to >= 20 ms; frame 1 had 5 cs -> 50 ms.
            assertTrue(frame0.durationMs >= MIN_GIF_FRAME_DURATION_MS)
            assertEquals(50L, frame1.durationMs)

            // Verify frame pixels remain isolated (deep copy, not shared SkPixelRef).
            val c0 = frame0.image.asSkiaBitmap().getColor(1, 1)
            val c1 = frame1.image.asSkiaBitmap().getColor(1, 1)
            assertNotEquals(c0, c1, "Frame 0 and frame 1 pixels must not alias each other")
        }
    }

    /**
     * Build a spec-compliant two-frame GIF89a in memory via JDK ImageIO so no binary fixtures
     * need to be checked into the repository.
     */
    private fun buildTwoFrameTestGif(delay1Centis: Int, delay2Centis: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("gif").next()
        val ios = ImageIO.createImageOutputStream(baos)
        writer.output = ios
        val param = writer.defaultWriteParam
        val frame0 = solidImage(Color(0xE5, 0x39, 0x35))
        val frame1 = solidImage(Color(0x7D, 0xF0, 0xC4))
        val imageType = ImageTypeSpecifier.createFromBufferedImageType(BufferedImage.TYPE_INT_RGB)

        writer.prepareWriteSequence(null)
        writer.writeToSequence(IIOImage(frame0, null, gifFrameMetadata(writer, imageType, param, delay1Centis)), param)
        writer.writeToSequence(IIOImage(frame1, null, gifFrameMetadata(writer, imageType, param, delay2Centis)), param)
        writer.endWriteSequence()
        ios.close()
        writer.dispose()
        return baos.toByteArray()
    }

    private fun solidImage(color: Color): BufferedImage =
        BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB).apply {
            val g = createGraphics()
            g.color = color
            g.fillRect(0, 0, 4, 4)
            g.dispose()
        }

    private fun gifFrameMetadata(
        writer: javax.imageio.ImageWriter,
        imageType: ImageTypeSpecifier,
        param: javax.imageio.ImageWriteParam,
        delayCentis: Int,
    ): javax.imageio.metadata.IIOMetadata {
        val metadata = writer.getDefaultImageMetadata(imageType, param)
        val formatName = metadata.nativeMetadataFormatName
        val root = metadata.getAsTree(formatName) as IIOMetadataNode
        val gce = findOrCreateChild(root, "GraphicControlExtension")
        gce.setAttribute("disposalMethod", "none")
        gce.setAttribute("userInputFlag", "FALSE")
        gce.setAttribute("transparentColorFlag", "FALSE")
        gce.setAttribute("delayTime", delayCentis.toString())
        gce.setAttribute("transparentColorIndex", "0")
        metadata.setFromTree(formatName, root)
        return metadata
    }

    private fun findOrCreateChild(root: IIOMetadataNode, name: String): IIOMetadataNode {
        for (i in 0 until root.length) {
            val child = root.item(i)
            if (child.nodeName.equals(name, ignoreCase = true)) return child as IIOMetadataNode
        }
        return IIOMetadataNode(name).also { root.appendChild(it) }
    }
}
