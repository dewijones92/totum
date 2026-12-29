package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class ConvertedShapesTest {

    private fun shapes(width: Int, height: Int, maxHeight: Int = 1080, kbps: Int? = null) =
        ConvertedShapes.of(PictureProbe("video/hevc", width, height, 0), maxHeight, kbps)

    private fun sizes(width: Int, height: Int, maxHeight: Int = 1080, kbps: Int? = null) =
        shapes(width, height, maxHeight, kbps).map { "${it.width}x${it.height}" }

    @Test
    fun `a 4K film can become 1080p, 720p or 480p`() {
        assertEquals(listOf("1920x1080", "1280x720", "854x480"), sizes(3840, 2160))
        assertEquals(listOf(8_000, 5_000, 2_400), shapes(3840, 2160).map { it.kbps })
    }

    @Test
    fun `a wide film keeps its shape`() = assertEquals(listOf("1920x804", "1280x536", "854x358"), sizes(3840, 1608))

    @Test
    fun `a film shot upright is as high as the TV at most`() =
        assertEquals(listOf("608x1080", "406x720", "270x480"), sizes(1080, 1920))

    @Test
    fun `a small picture is never made larger, and is offered once`() {
        assertEquals(listOf("640x360"), sizes(640, 360))
        assertEquals(480, shapes(640, 360).single().rung)
    }

    @Test
    fun `it is no taller than the device takes`() = assertEquals(listOf("1280x720", "854x480"), sizes(1920, 1080, 720))

    @Test
    fun `a slow link leaves out what it does not carry, but something always stays`() {
        assertEquals(listOf("1280x720", "854x480"), sizes(1920, 1080, kbps = 7_000))
        assertEquals(listOf("854x480"), sizes(1920, 1080, kbps = 500))
    }

    @Test
    fun `only the tallest one is thinned out to 30 pictures a second`() =
        assertEquals(listOf(30, 60, 60), shapes(1920, 1080).map { it.mostFps })

    @Test
    fun `any size gives even sizes in the right shape`() {
        val random = Random(323)
        repeat(2_000) {
            val width = random.nextInt(16, 8_000)
            val height = random.nextInt(16, 8_000)
            shapes(width, height).forEach { shape ->
                assertTrue("$width x $height -> $shape", shape.width % 2 == 0 && shape.height % 2 == 0)
                assertTrue("$width x $height -> $shape", shape.width <= 1920 && shape.height <= 1080)
                assertTrue("$width x $height -> $shape", shape.width <= width + 1 && shape.height <= height + 1)
                if (shape.width > 100 && shape.height > 100) {
                    val was = width.toDouble() / height
                    val isNow = shape.width.toDouble() / shape.height
                    assertTrue("$width x $height -> $shape", abs(was - isNow) / was < 0.02)
                }
            }
        }
    }
}
