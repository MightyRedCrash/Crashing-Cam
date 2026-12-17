package com.crashing.cam.camera

import kotlin.math.pow
import kotlin.math.roundToInt

enum class NightMode {
    OFF,
    ENHANCED,
    GREEN_VISION;

    companion object {
        fun fromString(value: String?): NightMode? {
            return when (value?.trim()?.uppercase()) {
                "OFF" -> OFF
                "ENHANCED" -> ENHANCED
                "GREEN_VISION", "GREEN" -> GREEN_VISION
                else -> null
            }
        }
    }
}

/**
 * Pure-Kotlin YUV_420_888 to NV21 converter with precomputed LUT night filters.
 * Handles arbitrary row/pixel strides (important for Unisoc/Samsung Galaxy A03 Camera2 buffers).
 */
object NightFilterProcessor {

    private val enhancedYLut: ByteArray = buildYLut(gamma = 0.48, gain = 1.65, shadowLift = 18.0)
    private val enhancedUvLut: ByteArray = buildDesaturateUvLut(factor = 0.65)
    private val greenYLut: ByteArray = buildYLut(gamma = 0.42, gain = 1.85, shadowLift = 22.0)

    private const val GREEN_U_BYTE: Byte = 88.toByte()
    private const val GREEN_V_BYTE: Byte = 88.toByte()

    private fun buildYLut(gamma: Double, gain: Double, shadowLift: Double): ByteArray {
        val lut = ByteArray(256)
        for (i in 0..255) {
            val normalized = i / 255.0
            val lifted = (normalized.pow(gamma) * 255.0 * gain) + shadowLift
            val clamped = lifted.roundToInt().coerceIn(0, 255)
            lut[i] = clamped.toByte()
        }
        return lut
    }

    private fun buildDesaturateUvLut(factor: Double): ByteArray {
        val lut = ByteArray(256)
        for (i in 0..255) {
            val shifted = 128.0 + ((i - 128.0) * factor)
            lut[i] = shifted.roundToInt().coerceIn(0, 255).toByte()
        }
        return lut
    }

    /**
     * Converts planar/semi-planar YUV_420_888 planes into tightly packed NV21 (Y + interleaved VU),
     * optionally applying [nightMode] LUT transforms in a single pass.
     */
    fun yuv420ToNv21(
        yBytes: ByteArray,
        uBytes: ByteArray,
        vBytes: ByteArray,
        width: Int,
        height: Int,
        yRowStride: Int,
        uvRowStride: Int,
        uvPixelStride: Int,
        nightMode: NightMode,
        reusableOut: ByteArray? = null
    ): ByteArray {
        require(width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0) {
            "Width and height must be positive even integers (got ${width}x$height)"
        }

        val ySize = width * height
        val totalSize = ySize + (ySize / 2)
        val out = if (reusableOut != null && reusableOut.size == totalSize) {
            reusableOut
        } else {
            ByteArray(totalSize)
        }

        val yLut = when (nightMode) {
            NightMode.OFF -> null
            NightMode.ENHANCED -> enhancedYLut
            NightMode.GREEN_VISION -> greenYLut
        }

        // Copy / transform Y plane
        var dstPos = 0
        for (row in 0 until height) {
            val rowStart = row * yRowStride
            if (yLut == null && yRowStride == width) {
                System.arraycopy(yBytes, rowStart, out, dstPos, width)
                dstPos += width
            } else if (yLut == null) {
                System.arraycopy(yBytes, rowStart, out, dstPos, width)
                dstPos += width
            } else {
                for (col in 0 until width) {
                    val raw = yBytes[rowStart + col].toInt() and 0xFF
                    out[dstPos++] = yLut[raw]
                }
            }
        }

        // Copy / transform UV plane into NV21 interleaved V, U
        val chromaHeight = height / 2
        val chromaWidth = width / 2

        if (nightMode == NightMode.GREEN_VISION) {
            var uvPos = ySize
            while (uvPos < totalSize) {
                out[uvPos++] = GREEN_V_BYTE
                out[uvPos++] = GREEN_U_BYTE
            }
            return out
        }

        val uvLut = if (nightMode == NightMode.ENHANCED) enhancedUvLut else null
        var uvDst = ySize
        for (row in 0 until chromaHeight) {
            val rowOffset = row * uvRowStride
            for (col in 0 until chromaWidth) {
                val srcIdx = rowOffset + col * uvPixelStride
                val vRaw = vBytes[srcIdx].toInt() and 0xFF
                val uRaw = uBytes[srcIdx].toInt() and 0xFF
                if (uvLut == null) {
                    out[uvDst++] = vRaw.toByte()
                    out[uvDst++] = uRaw.toByte()
                } else {
                    out[uvDst++] = uvLut[vRaw]
                    out[uvDst++] = uvLut[uRaw]
                }
            }
        }

        return out
    }

    /**
     * Rotates an NV21 buffer clockwise by 0, 90, 180, or 270 degrees.
     * Returns Triple(rotatedBytes, newWidth, newHeight).
     */
    fun rotateNv21(nv21: ByteArray, width: Int, height: Int, degrees: Int): Triple<ByteArray, Int, Int> {
        val norm = ((degrees % 360) + 360) % 360
        if (norm == 0) return Triple(nv21, width, height)

        val ySize = width * height
        val out = ByteArray(nv21.size)

        when (norm) {
            90 -> {
                var idx = 0
                for (x in 0 until width) {
                    for (y in height - 1 downTo 0) {
                        out[idx++] = nv21[y * width + x]
                    }
                }
                var uvIdx = ySize
                for (x in 0 until width step 2) {
                    for (y in (height / 2) - 1 downTo 0) {
                        val src = ySize + y * width + x
                        out[uvIdx++] = nv21[src]
                        out[uvIdx++] = nv21[src + 1]
                    }
                }
                return Triple(out, height, width)
            }
            180 -> {
                for (i in 0 until ySize) {
                    out[i] = nv21[ySize - 1 - i]
                }
                var uvDst = ySize
                var uvSrc = nv21.size - 2
                while (uvSrc >= ySize) {
                    out[uvDst++] = nv21[uvSrc]
                    out[uvDst++] = nv21[uvSrc + 1]
                    uvSrc -= 2
                }
                return Triple(out, width, height)
            }
            270 -> {
                var idx = 0
                for (x in width - 1 downTo 0) {
                    for (y in 0 until height) {
                        out[idx++] = nv21[y * width + x]
                    }
                }
                var uvIdx = ySize
                for (x in width - 2 downTo 0 step 2) {
                    for (y in 0 until (height / 2)) {
                        val src = ySize + y * width + x
                        out[uvIdx++] = nv21[src]
                        out[uvIdx++] = nv21[src + 1]
                    }
                }
                return Triple(out, height, width)
            }
            else -> return Triple(nv21, width, height)
        }
    }
}

/**
 * Thread-safe latest JPEG frame holder with sequence wait/notify for multi-client MJPEG streaming.
 */
class FrameBuffer {
    private val monitor = Object()
    private var latestJpeg: ByteArray? = null
    private var sequence: Long = 0L

    fun update(jpegBytes: ByteArray) {
        synchronized(monitor) {
            latestJpeg = jpegBytes
            sequence++
            monitor.notifyAll()
        }
    }

    fun getLatest(): ByteArray? = synchronized(monitor) { latestJpeg }

    fun currentSequence(): Long = synchronized(monitor) { sequence }

    /**
     * Blocks until a frame newer than [lastSequence] arrives or [timeoutMs] elapses.
     * Returns null on timeout.
     */
    fun waitForNextFrame(lastSequence: Long, timeoutMs: Long = 2000L): Pair<Long, ByteArray>? {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(monitor) {
            while (sequence <= lastSequence) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) return null
                monitor.wait(remaining)
            }
            val data = latestJpeg ?: return null
            return sequence to data
        }
    }
}
