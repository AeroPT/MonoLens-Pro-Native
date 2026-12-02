package com.monolens.nativepro.media

import android.location.Location
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

data class ExifMetadata(
    val timestampMs: Long,
    val width: Int,
    val height: Int,
    val iso: Int = 0,
    val exposureTimeNs: Long = 0L,
    val focalLengthMm: Float = 0f,
    val focalLength35mm: Int = 0,
    val aperture: Float = 0f,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val filterName: String = "",
    val captureModeLabel: String = ""
)

object ExifHelper {

    @Suppress("DEPRECATION")
    private val COPY_TAGS = arrayOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SPECIFICATION,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_APERTURE_VALUE,
        ExifInterface.TAG_SHUTTER_SPEED_VALUE,
        ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_EXPOSURE_MODE,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_SCENE_CAPTURE_TYPE,
        ExifInterface.TAG_COLOR_SPACE,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_SENSITIVITY_TYPE,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD
    )

    fun writeJpegExif(
        targetJpeg: File,
        sourceExifFile: File?,
        meta: ExifMetadata,
        location: Location? = null
    ) {
        if (!targetJpeg.exists()) return
        runCatching {
            val dst = ExifInterface(targetJpeg.absolutePath)
            val src = sourceExifFile?.takeIf { it.exists() }?.let {
                runCatching { ExifInterface(it.absolutePath) }.getOrNull()
            }

            if (src != null) {
                for (tag in COPY_TAGS) {
                    val v = src.getAttribute(tag)
                    if (!v.isNullOrBlank()) {
                        dst.setAttribute(tag, v)
                    }
                }
            }

            // Target bitmap is already upright after OffscreenGpuProcessor / GL FBO readback
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            if (meta.width > 0 && meta.height > 0) {
                dst.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, meta.width.toString())
                dst.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, meta.height.toString())
                dst.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, meta.width.toString())
                dst.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, meta.height.toString())
            }

            if (dst.getAttribute(ExifInterface.TAG_MAKE).isNullOrBlank()) {
                dst.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            }
            if (dst.getAttribute(ExifInterface.TAG_MODEL).isNullOrBlank()) {
                dst.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            }
            dst.setAttribute(ExifInterface.TAG_SOFTWARE, "MonoLens Pro")

            val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(meta.timestampMs))
            if (dst.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL).isNullOrBlank()) {
                dst.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
            }
            if (dst.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED).isNullOrBlank()) {
                dst.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDate)
            }
            dst.setAttribute(ExifInterface.TAG_DATETIME, exifDate)

            if (meta.iso > 0) {
                dst.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, meta.iso.toString())
                @Suppress("DEPRECATION")
                dst.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, meta.iso.toString())
            }

            if (meta.exposureTimeNs > 0L) {
                val expSec = meta.exposureTimeNs.toDouble() / 1_000_000_000.0
                dst.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.8f", expSec))
            }

            if (meta.aperture > 0f) {
                dst.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", meta.aperture))
                val apexAp = 2.0 * (ln(meta.aperture.toDouble()) / ln(2.0))
                val num = (apexAp * 100.0).roundToInt()
                dst.setAttribute(ExifInterface.TAG_APERTURE_VALUE, "$num/100")
            }

            if (meta.focalLengthMm > 0f) {
                val fNum = (meta.focalLengthMm * 100f).roundToInt().coerceAtLeast(1)
                dst.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$fNum/100")
            }

            if (meta.focalLength35mm > 0) {
                dst.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, meta.focalLength35mm.toString())
            }

            val commentParts = listOfNotNull(
                meta.filterName.takeIf { it.isNotBlank() },
                meta.captureModeLabel.takeIf { it.isNotBlank() }
            )
            if (commentParts.isNotEmpty()) {
                val desc = "MonoLens Pro · ${commentParts.joinToString(" · ")}"
                dst.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, desc)
                dst.setAttribute(ExifInterface.TAG_USER_COMMENT, desc)
            }

            val effectiveLocation = location ?: if (meta.latitude != null && meta.longitude != null) {
                Location("exif").apply {
                    latitude = meta.latitude
                    longitude = meta.longitude
                    if (meta.altitude != null) {
                        altitude = meta.altitude
                    }
                    time = meta.timestampMs
                }
            } else {
                null
            }
            if (effectiveLocation != null) {
                dst.setGpsInfo(effectiveLocation)
            }

            dst.saveAttributes()
        }
    }
}
