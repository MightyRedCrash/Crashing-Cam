package com.crashing.cam.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NightFilterProcessorTest {

    @Test
    fun yuv420ToNv21HandlesPaddedRowStrideAndPixelStride2() {
        val width = 4
        val height = 2
        val yRowStride = 6 // 2 bytes padding per row
        val yBytes = byteArrayOf(
            10, 20, 30, 40, 99, 99,
            50, 60, 70, 80, 99, 99
        )
        // UV height = 1, width = 2, pixelStride = 2 (interleaved semi-planar)
        val uBytes = byteArrayOf(100, 0, 110, 0)
        val vBytes = byteArrayOf(120, 0, 130.toByte(), 0)

        val nv21 = NightFilterProcessor.yuv420ToNv21(
            yBytes = yBytes,
            uBytes = uBytes,
            vBytes = vBytes,
            width = width,
            height = height,
            yRowStride = yRowStride,
            uvRowStride = 4,
            uvPixelStride = 2,
            nightMode = NightMode.OFF
        )

        assertEquals(12, nv21.size)
        // Y plane tightly packed
        assertEquals(10, nv21[0].toInt() and 0xFF)
        assertEquals(40, nv21[3].toInt() and 0xFF)
        assertEquals(50, nv21[4].toInt() and 0xFF)
        assertEquals(80, nv21[7].toInt() and 0xFF)
        // NV21 VU pairs
        assertEquals(120, nv21[8].toInt() and 0xFF)  // V0
        assertEquals(100, nv21[9].toInt() and 0xFF)  // U0
        assertEquals(130, nv21[10].toInt() and 0xFF) // V1
        assertEquals(110, nv21[11].toInt() and 0xFF) // U1
    }

    @Test
    fun enhancedNightModeBoostsLowLumaAndGreenVisionForcesGreenChroma() {
        val width = 2
        val height = 2
        val yBytes = byteArrayOf(20, 20, 20, 20)
        val uBytes = byteArrayOf(200.toByte())
        val vBytes = byteArrayOf(50)

        val enhanced = NightFilterProcessor.yuv420ToNv21(
            yBytes, uBytes, vBytes, width, height,
            yRowStride = 2, uvRowStride = 1, uvPixelStride = 1,
            nightMode = NightMode.ENHANCED
        )
        val lumaBoosted = enhanced[0].toInt() and 0xFF
        assertTrue("Expected boosted luma > 80, got $lumaBoosted", lumaBoosted > 80)

        val green = NightFilterProcessor.yuv420ToNv21(
            yBytes, uBytes, vBytes, width, height,
            yRowStride = 2, uvRowStride = 1, uvPixelStride = 1,
            nightMode = NightMode.GREEN_VISION
        )
        assertEquals(88, green[4].toInt() and 0xFF)
        assertEquals(88, green[5].toInt() and 0xFF)
    }

    @Test
    fun rotateNv21RotatesDimensionsAndPixelsFor90Degrees() {
        val width = 4
        val height = 2
        // 4x2 Y + 4 bytes VU = 12 bytes
        val nv21 = byteArrayOf(
            1, 2, 3, 4,
            5, 6, 7, 8,
            10, 20, 30, 40
        )
        val (rot, newW, newH) = NightFilterProcessor.rotateNv21(nv21, width, height, 90)
        assertEquals(2, newW)
        assertEquals(4, newH)
        assertEquals(12, rot.size)
        // Top row after 90 deg CW: (x=0,y=1)=5, (x=0,y=0)=1
        assertEquals(5, rot[0].toInt() and 0xFF)
        assertEquals(1, rot[1].toInt() and 0xFF)
        assertEquals(8, rot[6].toInt() and 0xFF)
        assertEquals(4, rot[7].toInt() and 0xFF)
    }
}
