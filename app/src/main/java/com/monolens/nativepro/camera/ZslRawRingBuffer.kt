package com.monolens.nativepro.camera

import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import java.nio.ByteBuffer

data class ZslRawFrame(
    val width: Int,
    val height: Int,
    val rawBytes: ByteArray,
    val sensorTimestampNs: Long,
    val wallTimestampMs: Long,
    val captureResult: TotalCaptureResult?,
    val iso: Int,
    val exposureNs: Long,
    val focalLengthMm: Float,
    val aperture: Float
)

/**
 * Thread-safe fixed-capacity ring buffer for continuous Camera2 RAW_SENSOR frames.
 * Pre-allocates frame ByteArrays to avoid GC pauses during 30fps ZSL preview streaming,
 * and pairs each RAW16 buffer with its TotalCaptureResult via SENSOR_TIMESTAMP.
 */
class ZslRawRingBuffer(private val capacity: Int = DEFAULT_CAPACITY) {

    companion object {
        const val DEFAULT_CAPACITY = 6
        private const val MAX_RESULT_CACHE = 32
    }

    private data class Slot(
        var width: Int = 0,
        var height: Int = 0,
        var rawBytes: ByteArray = ByteArray(0),
        var sensorTimestampNs: Long = 0L,
        var wallTimestampMs: Long = 0L,
        var captureResult: TotalCaptureResult? = null,
        var iso: Int = 0,
        var exposureNs: Long = 0L,
        var focalLengthMm: Float = 0f,
        var aperture: Float = 0f,
        var valid: Boolean = false
    )

    private val lock = Any()
    private val slots = Array(capacity) { Slot() }
    private var writeCursor = 0
    private val recentResults = LinkedHashMap<Long, TotalCaptureResult>(MAX_RESULT_CACHE + 4, 0.75f, false)

    fun pushImage(
        image: Image,
        fallbackIso: Int,
        fallbackExpNs: Long,
        fallbackFocalMm: Float,
        fallbackAperture: Float
    ) {
        val plane = image.planes.firstOrNull() ?: return
        val w = image.width
        val h = image.height
        val rowStride = plane.rowStride
        val tightlyPackedSize = w * h * 2
        if (tightlyPackedSize <= 0) return

        val buf = plane.buffer
        buf.rewind()
        val tsNs = image.timestamp
        val nowMs = System.currentTimeMillis()

        synchronized(lock) {
            val slot = slots[writeCursor]
            if (slot.rawBytes.size != tightlyPackedSize) {
                slot.rawBytes = ByteArray(tightlyPackedSize)
            }
            copyRaw16Tight(buf, w, h, rowStride, slot.rawBytes)

            val matched = recentResults[tsNs]
            slot.width = w
            slot.height = h
            slot.sensorTimestampNs = tsNs
            slot.wallTimestampMs = nowMs
            slot.captureResult = matched
            slot.iso = matched?.get(CaptureResult.SENSOR_SENSITIVITY) ?: fallbackIso
            slot.exposureNs = matched?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: fallbackExpNs
            slot.focalLengthMm = matched?.get(CaptureResult.LENS_FOCAL_LENGTH) ?: fallbackFocalMm
            slot.aperture = matched?.get(CaptureResult.LENS_APERTURE) ?: fallbackAperture
            slot.valid = true

            writeCursor = (writeCursor + 1) % capacity
        }
    }

    fun onCaptureResult(result: TotalCaptureResult) {
        val tsNs = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
        synchronized(lock) {
            recentResults[tsNs] = result
            if (recentResults.size > MAX_RESULT_CACHE) {
                val it = recentResults.entries.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            for (slot in slots) {
                if (slot.valid && slot.sensorTimestampNs == tsNs && slot.captureResult == null) {
                    slot.captureResult = result
                    result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { slot.iso = it }
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { slot.exposureNs = it }
                    result.get(CaptureResult.LENS_FOCAL_LENGTH)?.let { slot.focalLengthMm = it }
                    result.get(CaptureResult.LENS_APERTURE)?.let { slot.aperture = it }
                }
            }
        }
    }

    fun snapshotBurst(maxFrames: Int = capacity, maxAgeMs: Long = 2200L): List<ZslRawFrame> {
        val nowMs = System.currentTimeMillis()
        synchronized(lock) {
            val collected = mutableListOf<ZslRawFrame>()
            // Read oldest -> newest starting from writeCursor
            for (i in 0 until capacity) {
                val idx = (writeCursor + i) % capacity
                val s = slots[idx]
                if (!s.valid || s.rawBytes.isEmpty()) continue
                if (nowMs - s.wallTimestampMs > maxAgeMs) continue
                collected.add(
                    ZslRawFrame(
                        width = s.width,
                        height = s.height,
                        rawBytes = s.rawBytes.copyOf(),
                        sensorTimestampNs = s.sensorTimestampNs,
                        wallTimestampMs = s.wallTimestampMs,
                        captureResult = s.captureResult,
                        iso = s.iso,
                        exposureNs = s.exposureNs,
                        focalLengthMm = s.focalLengthMm,
                        aperture = s.aperture
                    )
                )
            }
            if (collected.size <= maxFrames) return collected
            return collected.takeLast(maxFrames)
        }
    }

    fun frameCount(): Int = synchronized(lock) {
        slots.count { it.valid }
    }

    fun clear() {
        synchronized(lock) {
            for (s in slots) {
                s.valid = false
                s.captureResult = null
                s.rawBytes = ByteArray(0)
            }
            writeCursor = 0
            recentResults.clear()
        }
    }

    private fun copyRaw16Tight(
        src: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        dest: ByteArray
    ) {
        val rowBytes = width * 2
        if (rowStride == rowBytes && src.remaining() >= rowBytes * height) {
            src.get(dest, 0, rowBytes * height)
            return
        }
        var dstOff = 0
        for (row in 0 until height) {
            val srcPos = row * rowStride
            if (srcPos + rowBytes <= src.limit()) {
                src.position(srcPos)
                src.get(dest, dstOff, rowBytes)
            }
            dstOff += rowBytes
        }
    }
}
