package com.monolens.nativepro.model

enum class BwColorFilterId(val id: String) {
    NEUTRAL("neutral"),
    YELLOW("yellow"),
    ORANGE("orange"),
    RED("red"),
    GREEN("green"),
    BLUE("blue");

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
    SENSOR_MAX("sensor_max");

    companion object {
        fun fromId(id: String?): CaptureMode =
            entries.firstOrNull { it.id == id } ?: SENSOR_MAX
    }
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
    val vignette: Float = 0f          // 0..1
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
    val zoomRatio: Float = 1.0f
)
