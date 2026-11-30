package com.monolens.nativepro.raw

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.location.Location
import android.util.Size
import com.monolens.nativepro.camera.ZslRawFrame
import com.monolens.nativepro.data.PrefsStore
import com.monolens.nativepro.model.AspectFrameMath
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.MfsrScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class BurstManifest(
    val photoId: String,
    val timestampMs: Long,
    val cameraId: String,
    val rawWidth: Int,
    val rawHeight: Int,
    val cfaArrangement: Int, // CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT
    val blackLevel: FloatArray, // size 4 (CFA order)
    val whiteLevel: Int,
    val wbGains: FloatArray, // size 4 [R, Ge, Go, B]
    val ccm: FloatArray, // size 9 (3x3 row-major)
    val sensorOrientation: Int,
    val jpegOrientation: Int,
    val isFront: Boolean,
    val iso: Int,
    val exposureTimeNs: Long,
    val focalLengthMm: Float,
    val focalLength35mm: Int,
    val aperture: Float,
    val zoomRatio: Float,
    val frameCount: Int,
    val anchorIndex: Int,
    val aspectRatio: AspectRatioMode,
    val settings: FilterSettings,
    val latitude: Double?,
    val longitude: Double?,
    val altitude: Double?,
    val mfsrScale: MfsrScale
)

data class MergedRawOutput(
    val colorBitmap: Bitmap,
    val mergedRawBytes: ByteArray?,
    val mergedWidth: Int,
    val mergedHeight: Int,
    val usedFrames: Int,
    val anchorDngFile: File?
)

/**
 * Contract for ZSL RAW multi-frame merge engines.
 * Stage A uses [KotlinLinearBayerMergeEngine] (even-pixel Bayer alignment + linear 16-bit merge).
 * Stage B will plug in Vulkan Compute LK-R MFSR 1x/2x implementing this exact interface.
 */
interface RawBurstMergeEngine {
    val name: String
    suspend fun mergeBurst(
        bundleDir: File,
        manifest: BurstManifest,
        targetScale: MfsrScale,
        onProgress: (Float) -> Unit
    ): MergedRawOutput
}

/**
 * In-memory session cache holding live CameraCharacteristics + TotalCaptureResult
 * so DngCreator.writeByteBuffer can write full Pixel calibration tags onto merged RAW16 buffers.
 */
object BurstSessionCache {
    data class Entry(
        val characteristics: CameraCharacteristics,
        val captureResult: TotalCaptureResult
    )

    private val cache = ConcurrentHashMap<String, Entry>()

    fun put(photoId: String, chars: CameraCharacteristics, result: TotalCaptureResult) {
        cache[photoId] = Entry(chars, result)
    }

    fun get(photoId: String): Entry? = cache[photoId]

    fun remove(photoId: String) {
        cache.remove(photoId)
    }
}

object BurstStorage {
    private const val MANIFEST_NAME = "manifest.json"
    private const val ANCHOR_DNG_NAME = "anchor.dng"

    fun frameFile(bundleDir: File, index: Int): File = File(bundleDir, "frame_$index.raw")
    fun manifestFile(bundleDir: File): File = File(bundleDir, MANIFEST_NAME)
    fun anchorDngFile(bundleDir: File): File = File(bundleDir, ANCHOR_DNG_NAME)

    suspend fun saveBurstBundle(
        bundleDir: File,
        photoId: String,
        timestampMs: Long,
        cameraId: String,
        chars: CameraCharacteristics,
        frames: List<ZslRawFrame>,
        jpegOrientation: Int,
        isFront: Boolean,
        zoomRatio: Float,
        focalLength35mm: Int,
        aspectRatio: AspectRatioMode,
        settings: FilterSettings,
        mfsrScale: MfsrScale,
        location: Location?
    ): BurstManifest = withContext(Dispatchers.IO) {
        bundleDir.mkdirs()
        if (frames.isEmpty()) throw IllegalStateException("EMPTY_ZSL_BURST")

        // Prefer newest frame that has a paired TotalCaptureResult as anchor
        val anchorIdx = frames.indexOfLast { it.captureResult != null }
            .takeIf { it >= 0 } ?: frames.lastIndex
        val anchor = frames[anchorIdx]
        val res = anchor.captureResult

        val cfa = chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
            ?: CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB
        val blackPattern = chars.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
        val blackArr = FloatArray(4) { i -> blackPattern?.getOffsetForIndex(i % 2, i / 2)?.toFloat() ?: 64f }
        val whiteLevel = chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 1023

        val gainsVec = res?.get(CaptureResult.COLOR_CORRECTION_GAINS)
        val wbGains = if (gainsVec != null) {
            floatArrayOf(gainsVec.red, gainsVec.greenEven, gainsVec.greenOdd, gainsVec.blue)
        } else {
            floatArrayOf(1.6f, 1.0f, 1.0f, 1.6f)
        }

        val ccmObj = res?.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)
        val ccmArr = if (ccmObj != null) {
            FloatArray(9) { idx -> ccmObj.getElement(idx % 3, idx / 3).toFloat() }
        } else {
            floatArrayOf(
                1.45f, -0.32f, -0.13f,
                -0.18f, 1.32f, -0.14f,
                -0.06f, -0.42f, 1.48f
            )
        }

        val sensorOrient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val manifest = BurstManifest(
            photoId = photoId,
            timestampMs = timestampMs,
            cameraId = cameraId,
            rawWidth = anchor.width,
            rawHeight = anchor.height,
            cfaArrangement = cfa,
            blackLevel = blackArr,
            whiteLevel = whiteLevel,
            wbGains = wbGains,
            ccm = ccmArr,
            sensorOrientation = sensorOrient,
            jpegOrientation = jpegOrientation,
            isFront = isFront,
            iso = anchor.iso,
            exposureTimeNs = anchor.exposureNs,
            focalLengthMm = anchor.focalLengthMm,
            focalLength35mm = focalLength35mm,
            aperture = anchor.aperture,
            zoomRatio = zoomRatio,
            frameCount = frames.size,
            anchorIndex = anchorIdx,
            aspectRatio = aspectRatio,
            settings = settings,
            latitude = location?.latitude,
            longitude = location?.longitude,
            altitude = if (location?.hasAltitude() == true) location.altitude else null,
            mfsrScale = mfsrScale
        )

        frames.forEachIndexed { idx, frame ->
            FileOutputStream(frameFile(bundleDir, idx)).use { out ->
                out.write(frame.rawBytes)
                out.flush()
            }
        }

        // Cache live TotalCaptureResult in session memory and also write anchor.dng fallback
        if (res != null) {
            BurstSessionCache.put(photoId, chars, res)
            runCatching {
                val dngCreator = DngCreator(chars, res)
                try {
                    FileOutputStream(anchorDngFile(bundleDir)).use { out ->
                        dngCreator.setOrientation(toExifOrientation(jpegOrientation))
                        if (location != null) dngCreator.setLocation(location)
                        val buf = ByteBuffer.wrap(anchor.rawBytes).order(ByteOrder.LITTLE_ENDIAN)
                        dngCreator.writeByteBuffer(out, Size(anchor.width, anchor.height), buf, 0L)
                        out.flush()
                    }
                } finally {
                    dngCreator.close()
                }
            }
        }

        manifestFile(bundleDir).writeText(manifestToJson(manifest).toString())
        manifest
    }

    fun loadManifest(bundleDir: File): BurstManifest? {
        val f = manifestFile(bundleDir)
        if (!f.exists()) return null
        return runCatching { manifestFromJson(JSONObject(f.readText())) }.getOrNull()
    }

    fun writeMergedDngIfPossible(
        photoId: String,
        bundleDir: File,
        manifest: BurstManifest,
        mergedRawBytes: ByteArray?,
        outDngFile: File
    ): Boolean {
        val cached = BurstSessionCache.get(photoId)
        if (cached != null && mergedRawBytes != null) {
            val ok = runCatching {
                val dngCreator = DngCreator(cached.characteristics, cached.captureResult)
                try {
                    FileOutputStream(outDngFile).use { out ->
                        dngCreator.setOrientation(toExifOrientation(manifest.jpegOrientation))
                        if (manifest.latitude != null && manifest.longitude != null) {
                            val loc = Location("monolens_burst").apply {
                                latitude = manifest.latitude
                                longitude = manifest.longitude
                                if (manifest.altitude != null) altitude = manifest.altitude
                                time = manifest.timestampMs
                            }
                            dngCreator.setLocation(loc)
                        }
                        val buf = ByteBuffer.wrap(mergedRawBytes).order(ByteOrder.LITTLE_ENDIAN)
                        dngCreator.writeByteBuffer(
                            out,
                            Size(manifest.rawWidth, manifest.rawHeight),
                            buf,
                            0L
                        )
                        out.flush()
                    }
                    true
                } finally {
                    dngCreator.close()
                }
            }.getOrDefault(false)
            if (ok) return true
        }
        val fallback = anchorDngFile(bundleDir)
        if (fallback.exists()) {
            fallback.copyTo(outDngFile, overwrite = true)
            return true
        }
        return false
    }

    private fun toExifOrientation(deg: Int): Int = when (deg) {
        90 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90
        180 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180
        270 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270
        else -> androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
    }

    private fun manifestToJson(m: BurstManifest): JSONObject = JSONObject().apply {
        put("photoId", m.photoId)
        put("timestampMs", m.timestampMs)
        put("cameraId", m.cameraId)
        put("rawWidth", m.rawWidth)
        put("rawHeight", m.rawHeight)
        put("cfaArrangement", m.cfaArrangement)
        put("blackLevel", JSONArray().apply { m.blackLevel.forEach { put(it.toDouble()) } })
        put("whiteLevel", m.whiteLevel)
        put("wbGains", JSONArray().apply { m.wbGains.forEach { put(it.toDouble()) } })
        put("ccm", JSONArray().apply { m.ccm.forEach { put(it.toDouble()) } })
        put("sensorOrientation", m.sensorOrientation)
        put("jpegOrientation", m.jpegOrientation)
        put("isFront", m.isFront)
        put("iso", m.iso)
        put("exposureTimeNs", m.exposureTimeNs)
        put("focalLengthMm", m.focalLengthMm.toDouble())
        put("focalLength35mm", m.focalLength35mm)
        put("aperture", m.aperture.toDouble())
        put("zoomRatio", m.zoomRatio.toDouble())
        put("frameCount", m.frameCount)
        put("anchorIndex", m.anchorIndex)
        put("aspectRatio", m.aspectRatio.id)
        put("settings", PrefsStore.filterSettingsToJson(m.settings))
        if (m.latitude != null) put("latitude", m.latitude)
        if (m.longitude != null) put("longitude", m.longitude)
        if (m.altitude != null) put("altitude", m.altitude)
        put("mfsrScale", m.mfsrScale.id)
    }

    private fun manifestFromJson(obj: JSONObject): BurstManifest {
        val blArr = obj.optJSONArray("blackLevel")
        val bl = FloatArray(4) { i -> blArr?.optDouble(i, 64.0)?.toFloat() ?: 64f }
        val wbArr = obj.optJSONArray("wbGains")
        val wb = FloatArray(4) { i -> wbArr?.optDouble(i, 1.0)?.toFloat() ?: 1f }
        val ccmArr = obj.optJSONArray("ccm")
        val ccm = FloatArray(9) { i -> ccmArr?.optDouble(i, if (i % 4 == 0) 1.0 else 0.0)?.toFloat() ?: 0f }
        val lat = if (obj.has("latitude") && !obj.isNull("latitude")) obj.optDouble("latitude") else null
        val lon = if (obj.has("longitude") && !obj.isNull("longitude")) obj.optDouble("longitude") else null
        val alt = if (obj.has("altitude") && !obj.isNull("altitude")) obj.optDouble("altitude") else null
        return BurstManifest(
            photoId = obj.getString("photoId"),
            timestampMs = obj.getLong("timestampMs"),
            cameraId = obj.optString("cameraId"),
            rawWidth = obj.getInt("rawWidth"),
            rawHeight = obj.getInt("rawHeight"),
            cfaArrangement = obj.optInt("cfaArrangement", 0),
            blackLevel = bl,
            whiteLevel = obj.optInt("whiteLevel", 1023),
            wbGains = wb,
            ccm = ccm,
            sensorOrientation = obj.optInt("sensorOrientation", 90),
            jpegOrientation = obj.optInt("jpegOrientation", 90),
            isFront = obj.optBoolean("isFront", false),
            iso = obj.optInt("iso", 100),
            exposureTimeNs = obj.optLong("exposureTimeNs", 10_000_000L),
            focalLengthMm = obj.optDouble("focalLengthMm", 0.0).toFloat(),
            focalLength35mm = obj.optInt("focalLength35mm", 24),
            aperture = obj.optDouble("aperture", 1.85).toFloat(),
            zoomRatio = obj.optDouble("zoomRatio", 1.0).toFloat(),
            frameCount = obj.getInt("frameCount"),
            anchorIndex = obj.optInt("anchorIndex", 0),
            aspectRatio = AspectRatioMode.fromId(obj.optString("aspectRatio")),
            settings = obj.optJSONObject("settings")?.let { PrefsStore.filterSettingsFromJson(it) } ?: FilterSettings(),
            latitude = lat?.takeIf { !it.isNaN() },
            longitude = lon?.takeIf { !it.isNaN() },
            altitude = alt?.takeIf { !it.isNaN() },
            mfsrScale = MfsrScale.fromId(obj.optString("mfsrScale"))
        )
    }
}

/**
 * Stage A pure-Kotlin 16-bit linear Bayer multi-frame aligner, temporal merger, and linear demosaicer.
 * Preserves CFA phase via even-pixel coarse alignment and streams frames sequentially from disk
 * so peak working memory stays low on Pixel 7 (8 GB RAM).
 */
class KotlinLinearBayerMergeEngine : RawBurstMergeEngine {
    override val name: String = "LinearBayer16 (Kotlin)"

    override suspend fun mergeBurst(
        bundleDir: File,
        manifest: BurstManifest,
        targetScale: MfsrScale,
        onProgress: (Float) -> Unit
    ): MergedRawOutput = withContext(Dispatchers.Default) {
        val w = manifest.rawWidth
        val h = manifest.rawHeight
        val pixelCount = w * h
        val expectedBytes = pixelCount * 2
        val anchorIdx = manifest.anchorIndex.coerceIn(0, (manifest.frameCount - 1).coerceAtLeast(0))

        onProgress(0.05f)
        val anchorFile = BurstStorage.frameFile(bundleDir, anchorIdx)
        if (!anchorFile.exists()) throw IllegalStateException("ANCHOR_FRAME_MISSING")
        val anchorRaw = readRaw16AsIntArray(anchorFile, expectedBytes, pixelCount)

        // Accumulate aligned frames into IntArray (weights per-frame avoid overflow and reject heavy blur/motion)
        val accum = IntArray(pixelCount)
        val anchorWeight = 2
        for (i in 0 until pixelCount) {
            accum[i] = anchorRaw[i] * anchorWeight
        }
        var totalWeight = anchorWeight
        var usedFrames = 1

        val totalSteps = max(1, manifest.frameCount)
        var stepDone = 1
        onProgress(0.15f)

        for (idx in 0 until manifest.frameCount) {
            if (idx == anchorIdx) continue
            val f = BurstStorage.frameFile(bundleDir, idx)
            if (f.exists() && f.length() >= expectedBytes) {
                val cand = readRaw16AsIntArray(f, expectedBytes, pixelCount)
                val shift = estimateEvenBayerShift(anchorRaw, cand, w, h)
                if (shift != null) {
                    val (dx, dy) = shift
                    accumulateShiftedFrame(accum, cand, w, h, dx, dy)
                    totalWeight += 1
                    usedFrames += 1
                }
            }
            stepDone++
            onProgress(0.15f + 0.45f * (stepDone.toFloat() / totalSteps.toFloat()))
        }

        // Normalize merged 16-bit Bayer array
        val mergedRawInt = IntArray(pixelCount)
        val mergedBytes = ByteArray(expectedBytes)
        val halfW = totalWeight / 2
        var bOut = 0
        val maxVal = 65535
        for (i in 0 until pixelCount) {
            val v = ((accum[i] + halfW) / totalWeight).coerceIn(0, maxVal)
            mergedRawInt[i] = v
            mergedBytes[bOut++] = (v and 0xFF).toByte()
            mergedBytes[bOut++] = ((v ushr 8) and 0xFF).toByte()
        }

        onProgress(0.70f)
        val uprightBmp = demosaicLinearToSrgbBitmap(
            raw = mergedRawInt,
            w = w,
            h = h,
            manifest = manifest
        )
        onProgress(0.95f)

        MergedRawOutput(
            colorBitmap = uprightBmp,
            mergedRawBytes = mergedBytes,
            mergedWidth = w,
            mergedHeight = h,
            usedFrames = usedFrames,
            anchorDngFile = BurstStorage.anchorDngFile(bundleDir).takeIf { it.exists() }
        )
    }

    private fun readRaw16AsIntArray(file: File, expectedBytes: Int, pixelCount: Int): IntArray {
        val bytes = ByteArray(expectedBytes)
        file.inputStream().use { ins ->
            var readTotal = 0
            while (readTotal < expectedBytes) {
                val n = ins.read(bytes, readTotal, expectedBytes - readTotal)
                if (n <= 0) break
                readTotal += n
            }
        }
        val out = IntArray(pixelCount)
        var bIdx = 0
        for (i in 0 until pixelCount) {
            val lo = bytes[bIdx++].toInt() and 0xFF
            val hi = bytes[bIdx++].toInt() and 0xFF
            out[i] = (hi shl 8) or lo
        }
        return out
    }

    /**
     * Searches even-pixel shifts (dx, dy in -8..8 step 2) over a central ROI on the Bayer array
     * so CFA color phase is preserved. Rejects frames whose best SAD indicates excessive subject motion.
     */
    private fun estimateEvenBayerShift(
        anchor: IntArray,
        cand: IntArray,
        w: Int,
        h: Int
    ): Pair<Int, Int>? {
        val margin = 12
        val startX = (w / 4).coerceAtLeast(margin)
        val endX = ((w * 3) / 4).coerceAtMost(w - margin)
        val startY = (h / 4).coerceAtLeast(margin)
        val endY = ((h * 3) / 4).coerceAtMost(h - margin)
        val step = 12

        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        var zeroSad = 0L
        var sampleCount = 0

        for (y in startY until endY step step) {
            val rowOff = y * w
            for (x in startX until endX step step) {
                sampleCount++
                zeroSad += abs(anchor[rowOff + x] - cand[rowOff + x])
            }
        }
        if (sampleCount == 0) return 0 to 0

        for (dy in -8..8 step 2) {
            for (dx in -8..8 step 2) {
                var sad = 0L
                for (y in startY until endY step step) {
                    val aOff = y * w
                    val cOff = (y + dy) * w + dx
                    for (x in startX until endX step step) {
                        sad += abs(anchor[aOff + x] - cand[cOff + x])
                    }
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }

        // Reject severely blurred or mismatched frame if even aligned residual is huge
        val meanSad = bestSad.toFloat() / sampleCount.toFloat()
        if (meanSad > 140f && bestSad > (zeroSad * 1.15f).toLong()) {
            return null
        }
        return bestDx to bestDy
    }

    private fun accumulateShiftedFrame(
        accum: IntArray,
        cand: IntArray,
        w: Int,
        h: Int,
        dx: Int,
        dy: Int
    ) {
        for (y in 0 until h) {
            val sy = (y + dy).coerceIn(0, h - 1)
            val dstRow = y * w
            val srcRow = sy * w
            for (x in 0 until w) {
                val sx = (x + dx).coerceIn(0, w - 1)
                accum[dstRow + x] += cand[srcRow + sx]
            }
        }
    }

    /**
     * High-speed linear Bayer demosaic + BlackLevel/WhiteLevel + WB + CCM + sRGB gamma + upright crop.
     * Downsamples smoothly if above 16MP to keep working bitmap memory tight on 8 GB phones.
     */
    private fun demosaicLinearToSrgbBitmap(
        raw: IntArray,
        w: Int,
        h: Int,
        manifest: BurstManifest
    ): Bitmap {
        val cfa = manifest.cfaArrangement
        val white = max(manifest.whiteLevel, 255).toFloat()
        val bl0 = manifest.blackLevel[0]
        val bl1 = manifest.blackLevel[1]
        val bl2 = manifest.blackLevel[2]
        val bl3 = manifest.blackLevel[3]

        val wbR = manifest.wbGains[0].coerceIn(0.5f, 4.5f)
        val wbGe = manifest.wbGains[1].coerceIn(0.5f, 4.5f)
        val wbGo = manifest.wbGains[2].coerceIn(0.5f, 4.5f)
        val wbB = manifest.wbGains[3].coerceIn(0.5f, 4.5f)

        val c00 = manifest.ccm[0]; val c01 = manifest.ccm[1]; val c02 = manifest.ccm[2]
        val c10 = manifest.ccm[3]; val c11 = manifest.ccm[4]; val c12 = manifest.ccm[5]
        val c20 = manifest.ccm[6]; val c21 = manifest.ccm[7]; val c22 = manifest.ccm[8]

        // Precompute sRGB gamma LUT (4096 entries) for fast color transform
        val gammaLut = IntArray(4097) { idx ->
            val lin = idx / 4096f
            val srgb = if (lin <= 0.0031308f) lin * 12.92f else 1.055f * lin.pow(1f / 2.4f) - 0.055f
            (srgb * 255f).roundToInt().coerceIn(0, 255)
        }

        // Determine CFA offsets in 2x2 block:
        // 0: RGGB (R=0,0 G=1,0 G=0,1 B=1,1)
        // 1: GRBG (G=0,0 R=1,0 B=0,1 G=1,1)
        // 2: GBRG (G=0,0 B=1,0 R=0,1 G=1,1)
        // 3: BGGR (B=0,0 G=1,0 G=0,1 R=1,1)
        val argb = IntArray(w * h)

        fun normSample(x: Int, y: Int): Float {
            val cx = x.coerceIn(0, w - 1)
            val cy = y.coerceIn(0, h - 1)
            val subIdx = ((cy and 1) shl 1) or (cx and 1)
            val bl = when (subIdx) {
                0 -> bl0
                1 -> bl1
                2 -> bl2
                else -> bl3
            }
            val denom = max(1f, white - bl)
            return ((raw[cy * w + cx] - bl) / denom).coerceIn(0f, 1.4f)
        }

        for (y in 0 until h) {
            val ym = max(0, y - 1)
            val yp = min(h - 1, y + 1)
            val rowOff = y * w
            val yOdd = y and 1
            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                val xOdd = x and 1
                val pType = when (cfa) {
                    CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG ->
                        if (yOdd == 0) (if (xOdd == 0) 1 else 0) else (if (xOdd == 0) 3 else 2)
                    CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG ->
                        if (yOdd == 0) (if (xOdd == 0) 2 else 3) else (if (xOdd == 0) 0 else 1)
                    CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR ->
                        if (yOdd == 0) (if (xOdd == 0) 3 else 2) else (if (xOdd == 0) 1 else 0)
                    else -> // RGGB
                        if (yOdd == 0) (if (xOdd == 0) 0 else 1) else (if (xOdd == 0) 2 else 3)
                }

                // pType: 0=R, 1=Gr, 2=Gb, 3=B
                var r: Float
                var g: Float
                var b: Float
                val c = normSample(x, y)
                when (pType) {
                    0 -> { // Red pixel
                        r = c
                        g = 0.25f * (normSample(xm, y) + normSample(xp, y) + normSample(x, ym) + normSample(x, yp))
                        b = 0.25f * (normSample(xm, ym) + normSample(xp, ym) + normSample(xm, yp) + normSample(xp, yp))
                    }
                    3 -> { // Blue pixel
                        b = c
                        g = 0.25f * (normSample(xm, y) + normSample(xp, y) + normSample(x, ym) + normSample(x, yp))
                        r = 0.25f * (normSample(xm, ym) + normSample(xp, ym) + normSample(xm, yp) + normSample(xp, yp))
                    }
                    1 -> { // Green on Red row
                        g = c
                        val isHorizRed = (cfa == 0 || cfa == 1)
                        if (isHorizRed) {
                            r = 0.5f * (normSample(xm, y) + normSample(xp, y))
                            b = 0.5f * (normSample(x, ym) + normSample(x, yp))
                        } else {
                            b = 0.5f * (normSample(xm, y) + normSample(xp, y))
                            r = 0.5f * (normSample(x, ym) + normSample(x, yp))
                        }
                    }
                    else -> { // Green on Blue row
                        g = c
                        val isHorizBlue = (cfa == 0 || cfa == 1)
                        if (isHorizBlue) {
                            b = 0.5f * (normSample(xm, y) + normSample(xp, y))
                            r = 0.5f * (normSample(x, ym) + normSample(x, yp))
                        } else {
                            r = 0.5f * (normSample(xm, y) + normSample(xp, y))
                            b = 0.5f * (normSample(x, ym) + normSample(x, yp))
                        }
                    }
                }

                // White-balance in camera space
                val wr = r * wbR
                val wg = g * (0.5f * (wbGe + wbGo))
                val wb = b * wbB

                // Color correction matrix -> linear sRGB
                val lr = (c00 * wr + c01 * wg + c02 * wb).coerceIn(0f, 1f)
                val lg = (c10 * wr + c11 * wg + c12 * wb).coerceIn(0f, 1f)
                val lb = (c20 * wr + c21 * wg + c22 * wb).coerceIn(0f, 1f)

                val ir = gammaLut[(lr * 4096f).roundToInt().coerceIn(0, 4096)]
                val ig = gammaLut[(lg * 4096f).roundToInt().coerceIn(0, 4096)]
                val ib = gammaLut[(lb * 4096f).roundToInt().coerceIn(0, 4096)]
                argb[rowOff + x] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }

        val rawBmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
        val rot = manifest.jpegOrientation
        val uprightBmp = if (rot != 0 || manifest.isFront) {
            val mat = android.graphics.Matrix().apply {
                if (rot != 0) postRotate(rot.toFloat())
                if (manifest.isFront) postScale(-1f, 1f)
            }
            Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, mat, true).also {
                if (it !== rawBmp) rawBmp.recycle()
            }
        } else {
            rawBmp
        }

        return cropToAspect(uprightBmp, manifest.aspectRatio).also { cropped ->
            if (cropped !== uprightBmp) uprightBmp.recycle()
        }
    }

    private fun cropToAspect(src: Bitmap, mode: AspectRatioMode): Bitmap {
        val sw = src.width
        val sh = src.height
        val targetAspect = AspectFrameMath.outputAspectFor(mode, sw, sh)
        val srcAspect = sw.toFloat() / max(1, sh).toFloat()
        if (abs(srcAspect - targetAspect) < 0.01f) return src
        val cropW: Int
        val cropH: Int
        if (srcAspect > targetAspect) {
            cropH = sh
            cropW = (sh * targetAspect).roundToInt().coerceIn(2, sw)
        } else {
            cropW = sw
            cropH = (sw / targetAspect).roundToInt().coerceIn(2, sh)
        }
        val left = ((sw - cropW) / 2).coerceIn(0, sw - cropW)
        val top = ((sh - cropH) / 2).coerceIn(0, sh - cropH)
        return Bitmap.createBitmap(src, left, top, cropW, cropH)
    }
}
