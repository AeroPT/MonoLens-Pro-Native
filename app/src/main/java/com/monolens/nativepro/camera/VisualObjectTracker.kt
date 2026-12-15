package com.monolens.nativepro.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Enhanced real-time visual object tracker operating directly on Camera2 Y-plane luminance frames.
 * Uses mean-normalized Sum of Absolute Differences (SAD) template matching at 320x240 resolution
 * with coarse-to-fine search and gentle template adaptation for superior object tracking stability.
 */
class VisualObjectTracker {

    companion object {
        const val PROC_W = 320
        const val PROC_H = 240
        private const val PATCH_RADIUS = 12 // 25x25 patch for robust feature context
        private const val PATCH_LEN = (PATCH_RADIUS * 2 + 1) * (PATCH_RADIUS * 2 + 1)
        private const val SEARCH_RADIUS = 28
    }

    private val grayDownsampled = IntArray(PROC_W * PROC_H)
    private val template = FloatArray(PATCH_LEN)
    private val candidatePatch = FloatArray(PATCH_LEN)
    private var templateMean = 0f

    @Volatile
    private var posBx = 0.5f

    @Volatile
    private var posBy = 0.5f

    @Volatile
    private var active = false

    @Volatile
    private var pendingInitBx: Float? = null

    @Volatile
    private var pendingInitBy: Float? = null

    @Volatile
    private var pendingRefresh = false

    private val lock = Any()

    fun requestStartAtSensorNorm(bx: Float, by: Float) {
        synchronized(lock) {
            pendingInitBx = bx.coerceIn(0.03f, 0.97f)
            pendingInitBy = by.coerceIn(0.03f, 0.97f)
            pendingRefresh = false
            posBx = pendingInitBx!!
            posBy = pendingInitBy!!
            active = true
        }
    }

    fun refreshTemplateAtCurrentPos() {
        synchronized(lock) {
            if (active && pendingInitBx == null) {
                pendingRefresh = true
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            active = false
            pendingInitBx = null
            pendingInitBy = null
            pendingRefresh = false
        }
    }

    fun isActive(): Boolean = active

    /**
     * Processes one Y-plane frame from Camera2 ImageReader.
     * Returns Triple(sensorX, sensorY, confidence) or null if inactive / awaiting init.
     */
    fun processYFrame(
        yBytes: ByteArray,
        srcW: Int,
        srcH: Int,
        rowStride: Int
    ): Triple<Float, Float, Float>? {
        if (!active || srcW <= 0 || srcH <= 0) return null

        synchronized(lock) {
            if (!active) return null

            downsampleY(yBytes, srcW, srcH, rowStride)

            val initBx = pendingInitBx
            val initBy = pendingInitBy
            if (initBx != null && initBy != null) {
                pendingInitBx = null
                pendingInitBy = null
                pendingRefresh = false
                val cx = (initBx * PROC_W).roundToInt().coerceIn(PATCH_RADIUS, PROC_W - 1 - PATCH_RADIUS)
                val cy = (initBy * PROC_H).roundToInt().coerceIn(PATCH_RADIUS, PROC_H - 1 - PATCH_RADIUS)
                templateMean = extractPatch(cx, cy, template).first
                posBx = initBx
                posBy = initBy
                return Triple(posBx, posBy, 1.0f)
            }

            if (pendingRefresh) {
                pendingRefresh = false
                val cx = (posBx * PROC_W).roundToInt().coerceIn(PATCH_RADIUS, PROC_W - 1 - PATCH_RADIUS)
                val cy = (posBy * PROC_H).roundToInt().coerceIn(PATCH_RADIUS, PROC_H - 1 - PATCH_RADIUS)
                templateMean = extractPatch(cx, cy, template).first
                return Triple(posBx, posBy, 1.0f)
            }

            val prevCx = (posBx * PROC_W).roundToInt().coerceIn(PATCH_RADIUS, PROC_W - 1 - PATCH_RADIUS)
            val prevCy = (posBy * PROC_H).roundToInt().coerceIn(PATCH_RADIUS, PROC_H - 1 - PATCH_RADIUS)

            val minX = max(PATCH_RADIUS, prevCx - SEARCH_RADIUS)
            val maxX = min(PROC_W - 1 - PATCH_RADIUS, prevCx + SEARCH_RADIUS)
            val minY = max(PATCH_RADIUS, prevCy - SEARCH_RADIUS)
            val maxY = min(PROC_H - 1 - PATCH_RADIUS, prevCy + SEARCH_RADIUS)

            var bestScore = Float.MAX_VALUE
            var bestX = prevCx
            var bestY = prevCy

            // Coarse 2px stride search
            var cy = minY
            while (cy <= maxY) {
                var cx = minX
                while (cx <= maxX) {
                    val score = evaluateCandidate(cx, cy, prevCx, prevCy)
                    if (score < bestScore) {
                        bestScore = score
                        bestX = cx
                        bestY = cy
                    }
                    cx += 2
                }
                cy += 2
            }

            // Fine 1px refinement around best coarse location
            val refMinX = max(minX, bestX - 1)
            val refMaxX = min(maxX, bestX + 1)
            val refMinY = max(minY, bestY - 1)
            val refMaxY = min(maxY, bestY + 1)

            for (fy in refMinY..refMaxY) {
                for (fx in refMinX..refMaxX) {
                    val score = evaluateCandidate(fx, fy, prevCx, prevCy)
                    if (score < bestScore) {
                        bestScore = score
                        bestX = fx
                        bestY = fy
                    }
                }
            }

            val confidence = (1f - bestScore / 45f).coerceIn(0f, 1f)
            if (confidence > 0.30f) {
                val targetX = bestX.toFloat() / PROC_W
                val targetY = bestY.toFloat() / PROC_H
                posBx = posBx * 0.45f + targetX * 0.55f
                posBy = posBy * 0.45f + targetY * 0.55f

                // Gentle template adaptation when confidence is high
                if (confidence > 0.65f) {
                    val (freshMean, freshVar) = extractPatch(bestX, bestY, candidatePatch)
                    if (freshVar > 20f) {
                        for (i in 0 until PATCH_LEN) {
                            template[i] = template[i] * 0.92f + candidatePatch[i] * 0.08f
                        }
                        templateMean = templateMean * 0.92f + freshMean * 0.08f
                    }
                }
            }

            return Triple(posBx, posBy, confidence)
        }
    }

    private fun downsampleY(yBytes: ByteArray, srcW: Int, srcH: Int, rowStride: Int) {
        val len = yBytes.size
        for (py in 0 until PROC_H) {
            val sy = (py * srcH) / PROC_H
            val rowOff = sy * rowStride
            val dstRow = py * PROC_W
            for (px in 0 until PROC_W) {
                val sx = (px * srcW) / PROC_W
                val idx = rowOff + sx
                grayDownsampled[dstRow + px] = if (idx < len) (yBytes[idx].toInt() and 0xFF) else 0
            }
        }
    }

    private fun extractPatch(cx: Int, cy: Int, out: FloatArray): Pair<Float, Float> {
        var sum = 0f
        var idx = 0
        for (dy in -PATCH_RADIUS..PATCH_RADIUS) {
            val rowOff = (cy + dy) * PROC_W
            for (dx in -PATCH_RADIUS..PATCH_RADIUS) {
                val v = grayDownsampled[rowOff + cx + dx].toFloat()
                out[idx++] = v
                sum += v
            }
        }
        val mean = sum / PATCH_LEN
        var varSum = 0f
        for (i in 0 until PATCH_LEN) {
            val d = out[i] - mean
            varSum += d * d
        }
        return mean to (varSum / PATCH_LEN)
    }

    private fun evaluateCandidate(cx: Int, cy: Int, prevCx: Int, prevCx_dummy: Int): Float {
        var sum = 0
        for (dy in -PATCH_RADIUS..PATCH_RADIUS) {
            val rowOff = (cy + dy) * PROC_W
            for (dx in -PATCH_RADIUS..PATCH_RADIUS) {
                sum += grayDownsampled[rowOff + cx + dx]
            }
        }
        val candMean = sum.toFloat() / PATCH_LEN
        var sad = 0f
        var idx = 0
        for (dy in -PATCH_RADIUS..PATCH_RADIUS) {
            val rowOff = (cy + dy) * PROC_W
            for (dx in -PATCH_RADIUS..PATCH_RADIUS) {
                val candVal = grayDownsampled[rowOff + cx + dx].toFloat() - candMean
                val tplVal = template[idx++] - templateMean
                sad += abs(candVal - tplVal)
            }
        }
        val dist = abs(cx - prevCx) + abs(cy - prevCx_dummy)
        return (sad / PATCH_LEN) + dist * 0.20f
    }
}
