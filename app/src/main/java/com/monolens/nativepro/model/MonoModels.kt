package com.monolens.nativepro.model

import kotlin.math.min
import kotlin.math.roundToInt

enum class BwColorFilterId(val id: String) {
    NEUTRAL("neutral"),
    YELLOW("yellow"),
    ORANGE("orange"),
    RED("red"),
    GREEN("green"),
    BLUE("blue"),
    HOYA_R72("hoya_r72"),
    HIGH_KEY("high_key"),
    MATTE_NOIR("matte_noir");

    companion object {
        fun fromId(id: String?): BwColorFilterId =
            entries.firstOrNull { it.id == id } ?: NEUTRAL
    }
}

enum class PeakingColorId(
    val id: String,
    val colorLong: Long,
    val r: Float,
    val g: Float,
    val b: Float
) {
    YELLOW("yellow", 0xFFFACC15L, 250f / 255f, 204f / 255f, 21f / 255f),
    RED("red", 0xFFEF4444L, 239f / 255f, 68f / 255f, 68f / 255f),
    CYAN("cyan", 0xFF22D3EEL, 34f / 255f, 211f / 255f, 238f / 255f),
    GREEN("green", 0xFF4ADE80L, 74f / 255f, 222f / 255f, 128f / 255f),
    WHITE("white", 0xFFFFFFFFL, 1f, 1f, 1f);

    companion object {
        fun fromId(id: String?): PeakingColorId =
            entries.firstOrNull { it.id == id } ?: YELLOW
    }
}

enum class CaptureMode(val id: String) {
    FAST("fast"),
    STREAM_4K("stream4k"),
    SENSOR_MAX("sensor_max"),
    ZSL_RAW("zsl_raw");

    companion object {
        fun fromId(id: String?): CaptureMode =
            entries.firstOrNull { it.id == id } ?: SENSOR_MAX
    }
}

enum class ScopeMode(val id: String) {
    OFF("off"),
    HISTOGRAM("histogram"),
    WAVEFORM("waveform");

    fun next(): ScopeMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromId(id: String?): ScopeMode =
            entries.firstOrNull { it.id == id } ?: HISTOGRAM
    }
}

enum class BurstStatus(val id: String) {
    NONE("none"),
    PENDING("pending"),
    PROCESSING("processing"),
    READY("ready"),
    FAILED("failed");

    companion object {
        fun fromId(id: String?): BurstStatus =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class MfsrScale(val id: String, val factor: Int) {
    SCALE_1X("1x", 1),
    SCALE_2X("2x", 2);

    companion object {
        fun fromId(id: String?): MfsrScale =
            entries.firstOrNull { it.id == id } ?: SCALE_1X
    }
}

data class WaveformFrame(
    val columns: Int = 48,
    val rows: Int = 24,
    val bins: IntArray = IntArray(48 * 24),
    val clipColumns: BooleanArray = BooleanArray(48),
    val clippedRatio: Float = 0f,
    val p99Raw: Int = 0
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

enum class GridMode(val id: String) {
    OFF("off"),
    GRID_3X3("3x3"),
    GRID_4X4("4x4"),
    PHI("phi"),
    DIAG("diag");

    fun next(): GridMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromId(id: String?): GridMode =
            entries.firstOrNull { it.id == id } ?: GRID_3X3
    }
}

enum class LevelMode(val id: String) {
    OFF("off"),
    CLASSIC("classic"),
    SONY("sony"),
    HASSELBLAD("hasselblad");

    fun next(): LevelMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromId(id: String?): LevelMode =
            entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

enum class LevelThickness(val id: String, val scale: Float) {
    THIN("thin", 0.65f),
    MEDIUM("medium", 1.0f),
    BOLD("bold", 1.45f);

    companion object {
        fun fromId(id: String?): LevelThickness =
            entries.firstOrNull { it.id == id } ?: MEDIUM
    }
}

enum class AspectRatioMode(
    val id: String,
    val label: String,
    val longSide: Float,
    val shortSide: Float
) {
    RATIO_4_3("4:3", "4:3", 4f, 3f),
    RATIO_3_2("3:2", "3:2", 3f, 2f),
    RATIO_1_1("1:1", "1:1", 1f, 1f),
    RATIO_16_9("16:9", "16:9", 16f, 9f),
    RATIO_XPAN("65:24", "XPAN", 65f, 24f);

    companion object {
        fun fromId(id: String?): AspectRatioMode =
            entries.firstOrNull { it.id == id } ?: RATIO_4_3
    }
}

data class AspectFrameRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

object AspectFrameMath {
    fun screenAspectFor(mode: AspectRatioMode, isLandscape: Boolean): Float {
        return when (mode) {
            AspectRatioMode.RATIO_XPAN ->
                if (isLandscape) mode.shortSide / mode.longSide else mode.longSide / mode.shortSide
            else -> mode.shortSide / mode.longSide
        }
    }

    fun outputAspectFor(mode: AspectRatioMode, srcWidth: Int, srcHeight: Int): Float {
        if (mode == AspectRatioMode.RATIO_XPAN) {
            return mode.longSide / mode.shortSide
        }
        return if (srcWidth >= srcHeight) {
            mode.longSide / mode.shortSide
        } else {
            mode.shortSide / mode.longSide
        }
    }

    fun computeScreenFrame(
        containerW: Int,
        containerH: Int,
        topInsetPx: Int,
        bottomInsetPx: Int,
        mode: AspectRatioMode,
        isLandscape: Boolean
    ): AspectFrameRect {
        val cw = containerW.coerceAtLeast(1)
        val ch = containerH.coerceAtLeast(1)
        val aspect = screenAspectFor(mode, isLandscape)

        val safeTop = topInsetPx.coerceIn(0, ch / 2)
        val safeBottom = (ch - bottomInsetPx).coerceIn(safeTop + 120, ch)
        val safeH = (safeBottom - safeTop).coerceAtLeast(120)

        var fw: Float
        var fh: Float
        if (cw.toFloat() / ch.toFloat() > aspect) {
            fh = ch.toFloat()
            fw = fh * aspect
        } else {
            fw = cw.toFloat()
            fh = fw / aspect
        }

        // For vertical XPan strip when held in landscape, keep inside safe area height so controls don't obscure edges
        if (mode == AspectRatioMode.RATIO_XPAN && isLandscape && fh > safeH) {
            fh = safeH.toFloat()
            fw = min(cw.toFloat(), fh * aspect)
        }

        val intW = fw.roundToInt().coerceIn(1, cw)
        val intH = fh.roundToInt().coerceIn(1, ch)
        val left = ((cw - intW) / 2).coerceAtLeast(0)
        val top = if (intH <= safeH) {
            safeTop + (safeH - intH) / 2
        } else {
            min(safeTop, ((ch - intH) / 2).coerceAtLeast(0))
        }
        return AspectFrameRect(left = left, top = top, width = intW, height = intH)
    }
}

data class LiveExposureInfo(
    val iso: Int = 0,
    val exposureNs: Long = 0L,
    val aperture: Float = 0f
)

data class LevelOrientation(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val deviceRotationDeg: Int = 0
)

enum class FocusMode(val id: String) {
    CONTINUOUS("continuous"),
    SINGLE_SHOT("single-shot");

    companion object {
        fun fromId(id: String?): FocusMode =
            entries.firstOrNull { it.id == id } ?: CONTINUOUS
    }
}

enum class ExposureMode(val id: String) {
    AUTO("auto"),
    MANUAL("manual");

    companion object {
        fun fromId(id: String?): ExposureMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class ControlTab {
    CURVES,
    EXPOSURE,
    LEVELS,
    FILM
}

data class CurvePoint(
    val x: Float,
    val y: Float
)

data class FilterSettings(
    val blackPoint: Float = 0f,       // 0..255
    val whitePoint: Float = 255f,     // 0..255
    val midTone: Float = 1.0f,        // 0.1..3.0 (Gamma)
    val contrast: Float = 1.0f,       // 0.5..2.0
    val outputBlack: Float = 0f,      // 0..255
    val outputWhite: Float = 255f,    // 0..255
    val exposureGain: Float = 1.0f,   // 0.25..4.0
    val curvePoints: List<CurvePoint> = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f)),
    val colorFilter: BwColorFilterId = BwColorFilterId.NEUTRAL,
    val grain: Float = 0f,            // 0..1
    val vignette: Float = 0f,         // 0..1
    val irWoodBoost: Float = 0.5f     // 0..1 (Destaque de Folhagem IR no filtro R72)
)

data class FilmRecipe(
    val id: String,
    val name: String,
    val isBuiltIn: Boolean = false,
    val settings: FilterSettings
)

data class LensOption(
    val cameraId: String,
    val label: String,
    val isFront: Boolean,
    val isUltraWide: Boolean,
    val isTele: Boolean,
    val minZoom: Float,
    val maxZoom: Float,
    val physicalTeleZoom: Float?,
    val baseFocalMm35: Int = 24,
    val rawSupported: Boolean,
    val hasAf: Boolean,
    val minFocusDistance: Float,
    val isoRange: IntRange,
    val exposureRangeNs: LongRange,
    val evRange: IntRange,
    val evStep: Float
)

data class CapturedPhoto(
    val id: String,
    val bwPath: String,
    val thumbnailPath: String,
    val originalPath: String? = null,
    val dngPath: String? = null,
    val captureMode: CaptureMode = CaptureMode.SENSOR_MAX,
    val timestamp: Long,
    val settings: FilterSettings,
    val width: Int = 0,
    val height: Int = 0,
    val iso: Int = 0,
    val exposureTimeNs: Long = 0L,
    val zoomRatio: Float = 1.0f,
    val focalLengthMm: Float = 0f,
    val focalLength35mm: Int = 0,
    val aperture: Float = 0f,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val burstStatus: BurstStatus = BurstStatus.NONE,
    val burstDirPath: String? = null,
    val burstFrameCount: Int = 0,
    val mfsrScale: MfsrScale = MfsrScale.SCALE_1X,
    val burstError: String? = null
)
