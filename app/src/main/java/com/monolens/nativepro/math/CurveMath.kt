package com.monolens.nativepro.math

import com.monolens.nativepro.model.CurvePoint
import com.monolens.nativepro.model.FilterSettings
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object CurveMath {

    data class CurvePreset(
        val id: String,
        val labelPt: String,
        val labelEn: String,
        val points: List<CurvePoint>
    )

    val PRESETS: List<CurvePreset> = listOf(
        CurvePreset(
            id = "linear",
            labelPt = "Linear",
            labelEn = "Linear",
            points = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
        ),
        CurvePreset(
            id = "contrast",
            labelPt = "Contraste S",
            labelEn = "S-Contrast",
            points = listOf(
                CurvePoint(0f, 0f),
                CurvePoint(0.25f, 0.16f),
                CurvePoint(0.75f, 0.84f),
                CurvePoint(1f, 1f)
            )
        ),
        CurvePreset(
            id = "shadows",
            labelPt = "Sombras +",
            labelEn = "Shadows +",
            points = listOf(
                CurvePoint(0f, 0.08f),
                CurvePoint(0.26f, 0.36f),
                CurvePoint(0.68f, 0.72f),
                CurvePoint(1f, 1f)
            )
        ),
        CurvePreset(
            id = "noir",
            labelPt = "Noir",
            labelEn = "Noir",
            points = listOf(
                CurvePoint(0f, 0f),
                CurvePoint(0.28f, 0.09f),
                CurvePoint(0.72f, 0.90f),
                CurvePoint(1f, 1f)
            )
        )
    )

    fun buildToneCurveFromControls(shadowsAdjust: Float, contrastAdjust: Float): List<CurvePoint> {
        val s = shadowsAdjust.coerceIn(-1f, 1f)
        val c = contrastAdjust.coerceIn(-1f, 1f)
        if (abs(s) < 0.01f && abs(c) < 0.01f) {
            return listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
        }
        val blackLift = if (s > 0f) s * 0.12f else 0f
        val shadowY = (0.25f + s * 0.16f - c * 0.12f).coerceIn(0f, 0.6f)
        val highlightY = (0.75f + c * 0.12f + s * 0.03f).coerceIn(shadowY + 0.08f, 1f)
        return listOf(
            CurvePoint(0f, blackLift),
            CurvePoint(0.25f, shadowY),
            CurvePoint(0.75f, highlightY),
            CurvePoint(1f, 1f)
        )
    }

    fun estimateToneMetrics(points: List<CurvePoint>): Pair<Float, Float> {
        return estimateToneMetricsFromLut(getCurveLut256(points))
    }

    fun estimateToneMetricsFromLut(lut: FloatArray): Pair<Float, Float> {
        val y0 = lut[0]
        val y25 = lut[64]
        val y75 = lut[191]
        val span = y75 - y25
        val contrast = ((span - 0.5f) / 0.24f).coerceIn(-1f, 1f)
        val neutralShadowAtContrast = 0.25f - contrast * 0.12f
        val shadowDelta = (y25 - neutralShadowAtContrast) + y0 * 0.6f
        val shadows = (shadowDelta / 0.16f).coerceIn(-1f, 1f)
        return shadows to contrast
    }

    fun isCurveNeutral(points: List<CurvePoint>): Boolean {
        if (points.isEmpty()) return true
        if (points.size == 2 &&
            abs(points[0].x) < 0.005f &&
            abs(points[0].y) < 0.005f &&
            abs(points[1].x - 1f) < 0.005f &&
            abs(points[1].y - 1f) < 0.005f
        ) {
            return true
        }
        val lut = getCurveLut256(points)
        for (i in 0 until 256 step 8) {
            if (abs(lut[i] - i / 255f) > 0.015f) return false
        }
        return true
    }

    /**
     * Fritsch-Carlson Monotone Cubic Spline LUT (256 entries, 0..1)
     */
    fun getCurveLut256(points: List<CurvePoint>): FloatArray {
        if (points.isEmpty()) {
            return FloatArray(256) { it / 255f }
        }

        val rawSorted = points
            .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }

        val sorted = mutableListOf<CurvePoint>()
        for (p in rawSorted) {
            if (sorted.isEmpty() || p.x - sorted.last().x > 0.001f) {
                sorted.add(p)
            } else {
                sorted[sorted.lastIndex] = p
            }
        }

        if (sorted.first().x > 0f) sorted.add(0, CurvePoint(0f, sorted.first().y))
        if (sorted.last().x < 1f) sorted.add(CurvePoint(1f, sorted.last().y))

        val n = sorted.size
        if (n < 2) {
            return FloatArray(256) { it / 255f }
        }

        val x = FloatArray(n) { sorted[it].x }
        val y = FloatArray(n) { sorted[it].y }
        val d = FloatArray(n - 1)
        val m = FloatArray(n)

        for (i in 0 until n - 1) {
            val dx = x[i + 1] - x[i]
            d[i] = if (dx == 0f) 0f else (y[i + 1] - y[i]) / dx
        }

        m[0] = d[0]
        m[n - 1] = d[n - 2]

        for (i in 1 until n - 1) {
            m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) * 0.5f
        }

        for (i in 0 until n - 1) {
            if (abs(d[i]) < 1e-6f) {
                m[i] = 0f
                m[i + 1] = 0f
            } else {
                val alpha = m[i] / d[i]
                val beta = m[i + 1] / d[i]
                val sq = alpha * alpha + beta * beta
                if (sq > 9f) {
                    val tau = 3f / sqrt(sq)
                    m[i] = tau * alpha * d[i]
                    m[i + 1] = tau * beta * d[i]
                }
            }
        }

        val lut = FloatArray(256)
        var seg = 0
        for (i in 0 until 256) {
            val t = i / 255f
            while (seg < n - 2 && t > x[seg + 1]) {
                seg++
            }
            val x0 = x[seg]
            val x1 = x[seg + 1]
            val y0 = y[seg]
            val y1 = y[seg + 1]
            val h = x1 - x0
            if (h <= 0f) {
                lut[i] = y0
                continue
            }
            val tNorm = (t - x0) / h
            val t2 = tNorm * tNorm
            val t3 = t2 * tNorm

            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + tNorm
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2

            val v = h00 * y0 + h10 * h * m[seg] + h01 * y1 + h11 * h * m[seg + 1]
            lut[i] = v.coerceIn(0f, 1f)
        }
        return lut
    }

    const val GPU_LUT_SIZE = 1024

    /**
     * Generates a 1024-entry float tone LUT (0..1) combining levels, gamma, contrast, spline curve, and output levels.
     */
    fun generateFloatLut1024(settings: FilterSettings): FloatArray {
        val neutralCurve = isCurveNeutral(settings.curvePoints)
        val curve256 = if (neutralCurve) null else getCurveLut256(settings.curvePoints)
        val lut = FloatArray(GPU_LUT_SIZE)

        val bpNorm = settings.blackPoint / 255f
        val wpNorm = settings.whitePoint / 255f
        val spanNorm = max(1f / 255f, wpNorm - bpNorm)
        val outBlack = settings.outputBlack / 255f
        val outSpan = (settings.outputWhite - settings.outputBlack) / 255f
        val expGain = settings.exposureGain

        for (i in 0 until GPU_LUT_SIZE) {
            val grayNorm = i.toFloat() / (GPU_LUT_SIZE - 1)
            val exposed = if (expGain == 1f) grayNorm else min(1f, grayNorm * expGain)

            var v = ((exposed - bpNorm) / spanNorm).coerceIn(0f, 1f)

            if (settings.midTone != 1f && v > 0f) {
                v = v.toDouble().pow(1.0 / settings.midTone.toDouble()).toFloat()
            }

            if (settings.contrast != 1f) {
                v = ((v - 0.5f) * settings.contrast + 0.5f).coerceIn(0f, 1f)
            }

            if (curve256 != null) {
                val pos = v * 255f
                val lo = floor(pos).toInt().coerceIn(0, 255)
                val hi = min(255, lo + 1)
                val frac = pos - lo
                v = curve256[lo] * (1f - frac) + curve256[hi] * frac
            }

            lut[i] = (v * outSpan + outBlack).coerceIn(0f, 1f)
        }
        return lut
    }

    /**
     * Packs 1024-entry float LUT into RGBA8 bytes (R = high byte, G = low byte for 16-bit precision in GLSL).
     */
    fun packLutRgba8(lut1024: FloatArray): ByteArray {
        val bytes = ByteArray(GPU_LUT_SIZE * 4)
        for (i in 0 until GPU_LUT_SIZE) {
            val scaled16 = (lut1024[i].coerceIn(0f, 1f) * 65535f).roundToInt().coerceIn(0, 65535)
            val hi = (scaled16 ushr 8) and 0xFF
            val lo = scaled16 and 0xFF
            val off = i * 4
            bytes[off] = hi.toByte()
            bytes[off + 1] = lo.toByte()
            bytes[off + 2] = hi.toByte()
            bytes[off + 3] = 0xFF.toByte()
        }
        return bytes
    }

    /**
     * 256-entry byte LUT for live Histogram calculation on the CPU Y-plane.
     */
    fun generateByteLut256(settings: FilterSettings): IntArray {
        return generateByteLut256FromFloat1024(generateFloatLut1024(settings))
    }

    fun generateByteLut256FromFloat1024(floatLut1024: FloatArray): IntArray {
        return IntArray(256) { i ->
            val idx = ((i / 255f) * (GPU_LUT_SIZE - 1)).roundToInt().coerceIn(0, GPU_LUT_SIZE - 1)
            (floatLut1024[idx] * 255f).roundToInt().coerceIn(0, 255)
        }
    }
}
