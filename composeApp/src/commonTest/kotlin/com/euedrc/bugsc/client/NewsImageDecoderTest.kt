package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NewsImageDecoderTest {
    @Test fun smallPngKeepsItsDimensionsRgbChannelOrderAndTransparency() = runBlocking {
        val image = platformDecodeNewsImage(NewsImageTestFixtures.rgbaPng, 384)
        assertEquals(4, image.width)
        assertEquals(3, image.height)
        val pixels = image.argb()
        assertEquals(0xffff0000.toInt(), pixels[0])
        assertEquals(0x8000ff00.toInt(), pixels[1])
        assertEquals(0, pixels[2] ushr 24)
        assertEquals(0xff0000ff.toInt(), pixels[3])
        assertEquals(0xffffff00.toInt(), pixels[4])
        assertEquals(0xff00ffff.toInt(), pixels[5])
        assertEquals(0xffff00ff.toInt(), pixels[6])
        assertEquals(0xffffffff.toInt(), pixels[7])
        assertEquals(0xff000000.toInt(), pixels[8])
        assertEquals(0xff64141e.toInt(), pixels[9])
    }

    @Test fun cardSamplingBoundsActualOutputAndPreservesTheEntireImageAndAspectRatio() = runBlocking {
        val image = platformDecodeNewsImage(NewsImageTestFixtures.largePng, 384)
        assertTrue(image.width in 300..384)
        assertTrue(image.height in 200..256)
        assertTrue(abs(image.width.toDouble() / image.height - 1.5) < 0.02)
        image.assertQuadrants(0xff0000, 0x00ff00, 0x0000ff, 0xffff00)
    }

    @Test fun losslessWebpPreservesAlphaAndSamplesLargeCard() = runBlocking {
        val tiny = platformDecodeNewsImage(NewsImageTestFixtures.rgbaWebp, 384)
        assertEquals(4, tiny.width)
        assertEquals(3, tiny.height)
        assertEquals(0x8000ff00.toInt(), tiny.argb()[1])
        val card = platformDecodeNewsImage(NewsImageTestFixtures.largeWebp, 384)
        assertTrue(card.width in 300..384)
        assertTrue(abs(card.width.toDouble() / card.height - 1.5) < 0.02)
        card.assertQuadrants(0xff0000, 0x00ff00, 0x0000ff, 0xffff00)
    }

    @Test fun rotatesExifJpegAndReturnsOnlyFirstGifFrame() = runBlocking {
        val rotated = platformDecodeNewsImage(NewsImageTestFixtures.rotatedJpeg, 384)
        assertEquals(16, rotated.width)
        assertEquals(24, rotated.height)
        rotated.assertQuadrants(0x0000ff, 0xff0000, 0xffff00, 0x00ff00, tolerance = 30)

        val still = platformDecodeNewsImage(NewsImageTestFixtures.animatedGif, 384)
        assertEquals(1, still.width)
        assertEquals(1, still.height)
        assertEquals(0xffff0000.toInt(), still.argb().single())
    }

    @Test fun oversizedPngSourceDimensionsAreRejectedEvenWithASmallOutputTarget() = runBlocking {
        for (encoded in listOf(NewsImageTestFixtures.oversizedEdgePng, NewsImageTestFixtures.oversizedPixelsPng)) {
            val failure = assertFailsWith<NewsImageException> { platformDecodeNewsImage(encoded, 384) }
            assertEquals(NewsImageError.TooLarge, failure.error)
        }
    }

    @Test fun gifFirstFrameUsesLogicalScreenBackgroundAndFrameOffset() = runBlocking {
        val canvas = platformDecodeNewsImage(NewsImageTestFixtures.insetGif, 384)
        assertEquals(4, canvas.width)
        assertEquals(3, canvas.height)
        val pixels = canvas.argb()
        assertEquals(0xff00ff00.toInt(), pixels[5])
        for ((index, pixel) in pixels.withIndex()) {
            if (index != 5) assertTrue(pixel ushr 24 == 0 || pixel == 0xffff0000.toInt(), "background pixel $index")
        }
    }

    @Test fun tinyGifFrameCannotBypassOversizedCanvasLimit() = runBlocking {
        val error = assertFailsWith<NewsImageException> {
            platformDecodeNewsImage(NewsImageTestFixtures.oversizedCanvasGif, 384)
        }.error
        // ImageIO can reject GIF metadata before reporting the logical dimensions.
        assertTrue(error == NewsImageError.TooLarge || error == NewsImageError.InvalidImage)
    }

    @Test fun invalidAndNonRasterInputsFailWithoutPublishingPixels() = runBlocking {
        for (encoded in listOf(byteArrayOf(), byteArrayOf(1, 2, 3, 4), "<svg width='4' height='4'/>".encodeToByteArray())) {
            assertEquals(NewsImageError.InvalidImage, assertFailsWith<NewsImageException> {
                platformDecodeNewsImage(encoded, 384)
            }.error)
        }
    }

    @Test fun callersCannotRequestUnboundedOutputDimensions() = runBlocking {
        for (target in listOf(0, -1, 2049, Int.MAX_VALUE)) {
            assertEquals(NewsImageError.InvalidSize, assertFailsWith<NewsImageException> {
                platformDecodeNewsImage(NewsImageTestFixtures.rgbaPng, target)
            }.error)
        }
    }

    private fun ImageBitmap.argb() = IntArray(width * height).also { readPixels(it) }

    private fun ImageBitmap.assertQuadrants(
        topLeft: Int,
        topRight: Int,
        bottomLeft: Int,
        bottomRight: Int,
        tolerance: Int = 0,
    ) {
        val pixels = argb()
        for ((index, expected) in listOf(topLeft, topRight, bottomLeft, bottomRight).withIndex()) {
            val x = if (index % 2 == 0) width / 4 else width * 3 / 4
            val y = if (index < 2) height / 4 else height * 3 / 4
            val actual = pixels[y * width + x]
            assertEquals(255, actual ushr 24)
            for (shift in listOf(16, 8, 0)) {
                val actualChannel = actual ushr shift and 255
                val expectedChannel = expected ushr shift and 255
                assertTrue(abs(actualChannel - expectedChannel) <= tolerance, "quadrant $index channel $shift: $actualChannel")
            }
        }
    }
}
