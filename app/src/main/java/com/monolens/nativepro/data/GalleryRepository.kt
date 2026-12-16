package com.monolens.nativepro.data

import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import com.monolens.nativepro.media.ExifHelper
import com.monolens.nativepro.media.ExifMetadata
import com.monolens.nativepro.model.BurstStatus
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.CapturedPhoto
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.MfsrScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class GalleryRepository(private val context: Context) {

    private val rootDir = File(context.filesDir, "monolens_gallery").apply { mkdirs() }
    private val burstsRootDir = File(rootDir, "bursts").apply { mkdirs() }
    private val indexFile = File(rootDir, "gallery_index.json")
    private val mutex = Mutex()

    private val _photos = MutableStateFlow<List<CapturedPhoto>>(emptyList())
    val photos: StateFlow<List<CapturedPhoto>> = _photos.asStateFlow()

    fun createBurstDir(id: String): File = File(burstsRootDir, id).apply { mkdirs() }

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val loaded = readIndexUnlocked().map { item ->
                if (item.burstStatus == BurstStatus.PROCESSING) {
                    item.copy(burstStatus = BurstStatus.PENDING)
                } else {
                    item
                }
            }
            _photos.value = loaded.sortedByDescending { it.timestamp }
        }
    }

    suspend fun saveNewPhoto(
        id: String,
        bwBitmap: Bitmap,
        originalFileOrBitmap: Any?, // File or Bitmap or null
        dngTempFile: File?,
        captureMode: CaptureMode,
        settings: FilterSettings,
        timestamp: Long,
        iso: Int = 0,
        exposureTimeNs: Long = 0L,
        zoomRatio: Float = 1.0f,
        focalLengthMm: Float = 0f,
        focalLength35mm: Int = 0,
        aperture: Float = 0f,
        exifSourceFile: File? = null,
        location: Location? = null,
        latitude: Double? = location?.latitude,
        longitude: Double? = location?.longitude,
        altitude: Double? = if (location?.hasAltitude() == true) location.altitude else null,
        burstStatus: BurstStatus = BurstStatus.NONE,
        burstDirPath: String? = null,
        burstFrameCount: Int = 0,
        mfsrScale: MfsrScale = MfsrScale.SCALE_1X
    ): CapturedPhoto = withContext(Dispatchers.IO) {
        val bwFile = File(rootDir, "MONO_$id.jpg")
        FileOutputStream(bwFile).use { out ->
            bwBitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
            out.flush()
        }

        val filterLabel = BwFilters.getDef(settings.colorFilter).labelEn
        val exifMeta = ExifMetadata(
            timestampMs = timestamp,
            width = bwBitmap.width,
            height = bwBitmap.height,
            iso = iso,
            exposureTimeNs = exposureTimeNs,
            focalLengthMm = focalLengthMm,
            focalLength35mm = focalLength35mm,
            aperture = aperture,
            latitude = latitude,
            longitude = longitude,
            altitude = altitude,
            filterName = filterLabel,
            captureModeLabel = captureMode.id
        )

        ExifHelper.writeJpegExif(
            targetJpeg = bwFile,
            sourceExifFile = exifSourceFile,
            meta = exifMeta,
            location = location
        )

        val thumbFile = File(rootDir, "THUMB_$id.jpg")
        val thumbBmp = createThumbnailBitmap(bwBitmap, 360)
        FileOutputStream(thumbFile).use { out ->
            thumbBmp.compress(Bitmap.CompressFormat.JPEG, 84, out)
            out.flush()
        }
        if (thumbBmp !== bwBitmap) {
            thumbBmp.recycle()
        }

        var origPath: String? = null
        if (originalFileOrBitmap is Bitmap) {
            val origFile = File(rootDir, "ORIG_$id.jpg")
            FileOutputStream(origFile).use { out ->
                originalFileOrBitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
                out.flush()
            }
            ExifHelper.writeJpegExif(
                targetJpeg = origFile,
                sourceExifFile = exifSourceFile,
                meta = exifMeta.copy(
                    width = originalFileOrBitmap.width,
                    height = originalFileOrBitmap.height,
                    filterName = "Color Original"
                ),
                location = location
            )
            origPath = origFile.absolutePath
        } else if (originalFileOrBitmap is File && originalFileOrBitmap.exists()) {
            val origFile = File(rootDir, "ORIG_$id.jpg")
            originalFileOrBitmap.copyTo(origFile, overwrite = true)
            origPath = origFile.absolutePath
        }

        var dngPath: String? = null
        if (dngTempFile != null && dngTempFile.exists()) {
            val permDng = File(rootDir, "RAW_$id.dng")
            dngTempFile.copyTo(permDng, overwrite = true)
            dngTempFile.delete()
            dngPath = permDng.absolutePath
        }

        val entry = CapturedPhoto(
            id = id,
            bwPath = bwFile.absolutePath,
            thumbnailPath = thumbFile.absolutePath,
            originalPath = origPath,
            dngPath = dngPath,
            captureMode = captureMode,
            timestamp = timestamp,
            settings = settings,
            width = bwBitmap.width,
            height = bwBitmap.height,
            iso = iso,
            exposureTimeNs = exposureTimeNs,
            zoomRatio = zoomRatio,
            focalLengthMm = focalLengthMm,
            focalLength35mm = focalLength35mm,
            aperture = aperture,
            latitude = latitude,
            longitude = longitude,
            altitude = altitude,
            burstStatus = burstStatus,
            burstDirPath = burstDirPath,
            burstFrameCount = burstFrameCount,
            mfsrScale = mfsrScale
        )

        mutex.withLock {
            val updated = listOf(entry) + _photos.value
            _photos.value = updated
            writeIndexUnlocked(updated)
        }
        entry
    }

    suspend fun markBurstStatus(
        id: String,
        status: BurstStatus,
        error: String? = null
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _photos.value.map { item ->
                if (item.id == id) item.copy(burstStatus = status, burstError = error) else item
            }
            _photos.value = updated
            writeIndexUnlocked(updated)
        }
    }

    suspend fun applyMergedBurstResult(
        id: String,
        bwBitmap: Bitmap,
        colorBitmap: Bitmap?,
        mergedDngTempFile: File?,
        usedFrames: Int,
        mfsrScale: MfsrScale
    ): CapturedPhoto? = withContext(Dispatchers.IO) {
        val current = _photos.value.firstOrNull { it.id == id } ?: return@withContext null

        val bwFile = File(current.bwPath)
        FileOutputStream(bwFile).use { out ->
            bwBitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
            out.flush()
        }

        val loc = if (current.latitude != null && current.longitude != null) {
            Location("monolens").apply {
                latitude = current.latitude
                longitude = current.longitude
                if (current.altitude != null) altitude = current.altitude
                time = current.timestamp
            }
        } else null

        val filterLabel = BwFilters.getDef(current.settings.colorFilter).labelEn
        val exifMeta = ExifMetadata(
            timestampMs = current.timestamp,
            width = bwBitmap.width,
            height = bwBitmap.height,
            iso = current.iso,
            exposureTimeNs = current.exposureTimeNs,
            focalLengthMm = current.focalLengthMm,
            focalLength35mm = current.focalLength35mm,
            aperture = current.aperture,
            latitude = current.latitude,
            longitude = current.longitude,
            altitude = current.altitude,
            filterName = filterLabel,
            captureModeLabel = "${current.captureMode.id}_${usedFrames}f"
        )
        ExifHelper.writeJpegExif(
            targetJpeg = bwFile,
            sourceExifFile = null,
            meta = exifMeta,
            location = loc
        )

        val thumbFile = File(current.thumbnailPath)
        val thumbBmp = createThumbnailBitmap(bwBitmap, 360)
        FileOutputStream(thumbFile).use { out ->
            thumbBmp.compress(Bitmap.CompressFormat.JPEG, 84, out)
            out.flush()
        }
        if (thumbBmp !== bwBitmap) thumbBmp.recycle()

        var origPath = current.originalPath
        if (colorBitmap != null) {
            val origFile = File(rootDir, "ORIG_${current.id}.jpg")
            FileOutputStream(origFile).use { out ->
                colorBitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
                out.flush()
            }
            ExifHelper.writeJpegExif(
                targetJpeg = origFile,
                sourceExifFile = null,
                meta = exifMeta.copy(
                    width = colorBitmap.width,
                    height = colorBitmap.height,
                    filterName = "Color Linear Merge (${usedFrames}F)"
                ),
                location = loc
            )
            origPath = origFile.absolutePath
        }

        var dngPath = current.dngPath
        if (mergedDngTempFile != null && mergedDngTempFile.exists()) {
            val permDng = File(rootDir, "RAW_${current.id}.dng")
            mergedDngTempFile.copyTo(permDng, overwrite = true)
            mergedDngTempFile.delete()
            dngPath = permDng.absolutePath
        }

        // Reclaim ~150MB temporary RAW burst frames once merged DNG + JPG are safely persisted
        current.burstDirPath?.let { dirPath ->
            runCatching { File(dirPath).deleteRecursively() }
        }

        var updatedEntry: CapturedPhoto? = null
        mutex.withLock {
            val updated = _photos.value.map { item ->
                if (item.id == id) {
                    item.copy(
                        originalPath = origPath,
                        dngPath = dngPath,
                        width = bwBitmap.width,
                        height = bwBitmap.height,
                        burstStatus = BurstStatus.READY,
                        burstDirPath = null,
                        burstFrameCount = usedFrames,
                        mfsrScale = mfsrScale,
                        burstError = null
                    ).also { updatedEntry = it }
                } else {
                    item
                }
            }
            _photos.value = updated
            writeIndexUnlocked(updated)
        }
        updatedEntry
    }

    suspend fun deletePhotos(ids: Set<String>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        mutex.withLock {
            val current = _photos.value
            val toDelete = current.filter { it.id in ids }
            val remaining = current.filterNot { it.id in ids }

            for (item in toDelete) {
                File(item.bwPath).delete()
                File(item.thumbnailPath).delete()
                item.burstDirPath?.let { dirPath ->
                    runCatching { File(dirPath).deleteRecursively() }
                }
                // Only delete originalPath/dngPath if not referenced by a remaining edited copy
                item.originalPath?.let { op ->
                    if (remaining.none { it.originalPath == op }) {
                        File(op).delete()
                    }
                }
                item.dngPath?.let { dp ->
                    if (remaining.none { it.dngPath == dp }) {
                        File(dp).delete()
                    }
                }
            }
            _photos.value = remaining
            writeIndexUnlocked(remaining)
        }
    }

    private fun readIndexUnlocked(): List<CapturedPhoto> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val bwPath = obj.optString("bwPath")
                    if (bwPath.isBlank() || !File(bwPath).exists()) continue
                    val sObj = obj.optJSONObject("settings")
                    val lat = if (obj.has("latitude") && !obj.isNull("latitude")) obj.optDouble("latitude") else null
                    val lon = if (obj.has("longitude") && !obj.isNull("longitude")) obj.optDouble("longitude") else null
                    val alt = if (obj.has("altitude") && !obj.isNull("altitude")) obj.optDouble("altitude") else null
                    add(
                        CapturedPhoto(
                            id = obj.optString("id"),
                            bwPath = bwPath,
                            thumbnailPath = obj.optString("thumbnailPath", bwPath),
                            originalPath = obj.optString("originalPath").takeIf { it.isNotBlank() && File(it).exists() },
                            dngPath = obj.optString("dngPath").takeIf { it.isNotBlank() && File(it).exists() },
                            captureMode = CaptureMode.fromId(obj.optString("captureMode")),
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                            settings = if (sObj != null) PrefsStore.filterSettingsFromJson(sObj) else FilterSettings(),
                            width = obj.optInt("width", 0),
                            height = obj.optInt("height", 0),
                            iso = obj.optInt("iso", 0),
                            exposureTimeNs = obj.optLong("exposureTimeNs", 0L),
                            zoomRatio = obj.optDouble("zoomRatio", 1.0).toFloat(),
                            focalLengthMm = obj.optDouble("focalLengthMm", 0.0).toFloat(),
                            focalLength35mm = obj.optInt("focalLength35mm", 0),
                            aperture = obj.optDouble("aperture", 0.0).toFloat(),
                            latitude = lat?.takeIf { !it.isNaN() },
                            longitude = lon?.takeIf { !it.isNaN() },
                            altitude = alt?.takeIf { !it.isNaN() },
                            burstStatus = BurstStatus.fromId(obj.optString("burstStatus", BurstStatus.NONE.id)),
                            burstDirPath = obj.optString("burstDirPath").takeIf { it.isNotBlank() && File(it).exists() },
                            burstFrameCount = obj.optInt("burstFrameCount", 0),
                            mfsrScale = MfsrScale.fromId(obj.optString("mfsrScale", MfsrScale.SCALE_1X.id)),
                            burstError = obj.optString("burstError").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeIndexUnlocked(items: List<CapturedPhoto>) {
        val arr = JSONArray()
        for (p in items) {
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("bwPath", p.bwPath)
                    put("thumbnailPath", p.thumbnailPath)
                    put("originalPath", p.originalPath ?: "")
                    put("dngPath", p.dngPath ?: "")
                    put("captureMode", p.captureMode.id)
                    put("timestamp", p.timestamp)
                    put("settings", PrefsStore.filterSettingsToJson(p.settings))
                    put("width", p.width)
                    put("height", p.height)
                    put("iso", p.iso)
                    put("exposureTimeNs", p.exposureTimeNs)
                    put("zoomRatio", p.zoomRatio.toDouble())
                    put("focalLengthMm", p.focalLengthMm.toDouble())
                    put("focalLength35mm", p.focalLength35mm)
                    put("aperture", p.aperture.toDouble())
                    if (p.latitude != null) put("latitude", p.latitude)
                    if (p.longitude != null) put("longitude", p.longitude)
                    if (p.altitude != null) put("altitude", p.altitude)
                    put("burstStatus", p.burstStatus.id)
                    put("burstDirPath", p.burstDirPath ?: "")
                    put("burstFrameCount", p.burstFrameCount)
                    put("mfsrScale", p.mfsrScale.id)
                    if (p.burstError != null) put("burstError", p.burstError)
                }
            )
        }
        val tmp = File(rootDir, "gallery_index.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(indexFile)
    }

    private fun createThumbnailBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(src.width, src.height)
        if (maxSide <= maxDim) return src
        val scale = min(1f, maxDim.toFloat() / maxSide.toFloat())
        val tw = max(1, (src.width * scale).roundToInt())
        val th = max(1, (src.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(src, tw, th, true)
    }
}
