package com.dewijones92.totum.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceBubbleTransformTest {

    @Test
    fun `portrait phone with 270 sensor applies zero extra rotation and keeps 3 by 4 upright crop`() {
        val transform = faceBubbleTransform(
            bufferWidth = PREVIEW_WIDTH,
            bufferHeight = PREVIEW_HEIGHT,
            sensorOrientation = SENSOR_270,
            displayDegrees = ROT_0,
        )

        assertEquals(PREVIEW_HEIGHT, transform.uprightWidth)
        assertEquals(PREVIEW_WIDTH, transform.uprightHeight)
        assertEquals(ROT_0, transform.rotationDegrees)
        assertEquals(1f, transform.preScaleX, EPSILON)
        assertEquals(ASPECT_RATIO, transform.preScaleY, EPSILON)

        val (drawnWidth, drawnHeight) = transform.drawnSizeIn(BUBBLE_SIDE_PX)
        assertEquals(BUBBLE_SIDE_PX.toFloat(), drawnWidth, EPSILON)
        assertEquals(BUBBLE_SIDE_PX * ASPECT_RATIO, drawnHeight, EPSILON)
    }

    @Test
    fun `sensor 270 and sensor 90 compensate only for display rotation across all four orientations`() {
        val expectedRotations = mapOf(
            ROT_0 to ROT_0,
            ROT_90 to ROT_270,
            ROT_180 to ROT_180,
            ROT_270 to ROT_90,
        )

        listOf(SENSOR_270, SENSOR_90).forEach { sensor ->
            expectedRotations.forEach { (display, expectedRotation) ->
                val transform = faceBubbleTransform(
                    bufferWidth = PREVIEW_WIDTH,
                    bufferHeight = PREVIEW_HEIGHT,
                    sensorOrientation = sensor,
                    displayDegrees = display,
                )

                assertEquals("sensor=$sensor display=$display rotation", expectedRotation, transform.rotationDegrees)
                assertEquals("sensor=$sensor upright width", PREVIEW_HEIGHT, transform.uprightWidth)
                assertEquals("sensor=$sensor upright height", PREVIEW_WIDTH, transform.uprightHeight)

                val (drawnWidth, drawnHeight) = transform.drawnSizeIn(BUBBLE_SIDE_PX)
                val isLandscape = display == ROT_90 || display == ROT_270
                val expectedWidth = if (isLandscape) BUBBLE_SIDE_PX * ASPECT_RATIO else BUBBLE_SIDE_PX.toFloat()
                val expectedHeight = if (isLandscape) BUBBLE_SIDE_PX.toFloat() else BUBBLE_SIDE_PX * ASPECT_RATIO
                assertEquals("sensor=$sensor display=$display width", expectedWidth, drawnWidth, EPSILON)
                assertEquals("sensor=$sensor display=$display height", expectedHeight, drawnHeight, EPSILON)
                assertTrue(minOf(drawnWidth, drawnHeight) >= BUBBLE_SIDE_PX - EPSILON)
            }
        }
    }

    @Test
    fun `landscape-natural sensor 0 and 180 keep landscape upright dimensions and swap in portrait rotation`() {
        listOf(ROT_0, ROT_180).forEach { sensor ->
            val natural = faceBubbleTransform(PREVIEW_WIDTH, PREVIEW_HEIGHT, sensor, ROT_0)
            assertEquals(PREVIEW_WIDTH, natural.uprightWidth)
            assertEquals(PREVIEW_HEIGHT, natural.uprightHeight)
            assertEquals(ROT_0, natural.rotationDegrees)
            val (natW, natH) = natural.drawnSizeIn(BUBBLE_SIDE_PX)
            assertEquals(BUBBLE_SIDE_PX * ASPECT_RATIO, natW, EPSILON)
            assertEquals(BUBBLE_SIDE_PX.toFloat(), natH, EPSILON)

            val rotated = faceBubbleTransform(PREVIEW_WIDTH, PREVIEW_HEIGHT, sensor, ROT_90)
            assertEquals(ROT_270, rotated.rotationDegrees)
            val (rotW, rotH) = rotated.drawnSizeIn(BUBBLE_SIDE_PX)
            assertEquals(BUBBLE_SIDE_PX.toFloat(), rotW, EPSILON)
            assertEquals(BUBBLE_SIDE_PX * ASPECT_RATIO, rotH, EPSILON)
        }
    }

    @Test
    fun `square preview needs no aspect stretching and invalid sizes fall back to unit scale`() {
        val square = faceBubbleTransform(PREVIEW_HEIGHT, PREVIEW_HEIGHT, SENSOR_270, ROT_0)
        assertEquals(1f, square.preScaleX, EPSILON)
        assertEquals(1f, square.preScaleY, EPSILON)

        val empty = faceBubbleTransform(0, PREVIEW_HEIGHT, SENSOR_270, ROT_0)
        assertEquals(1f, empty.preScaleX, EPSILON)
        assertEquals(1f, empty.preScaleY, EPSILON)
    }

    private companion object {
        const val PREVIEW_WIDTH = 640
        const val PREVIEW_HEIGHT = 480
        const val ASPECT_RATIO = 640f / 480f
        const val BUBBLE_SIDE_PX = 300
        const val SENSOR_90 = 90
        const val SENSOR_270 = 270
        const val ROT_0 = 0
        const val ROT_90 = 90
        const val ROT_180 = 180
        const val ROT_270 = 270
        const val EPSILON = 0.001f
    }
}
