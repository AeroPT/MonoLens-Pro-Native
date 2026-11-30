package com.monolens.nativepro.raw

import android.graphics.Bitmap
import android.util.Log
import com.monolens.nativepro.model.AspectFrameMath
import com.monolens.nativepro.model.MfsrScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

fun interface VulkanProgressCallback {
    fun onProgress(progress: Float)
}

object VulkanNativeBridge {
    private const val TAG = "MonoLensVulkanBridge"

    val libraryLoaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("monolens_vulkan")
            true
        }.onFailure {
            Log.w(TAG, "monolens_vulkan native lib unavailable: ${it.message}")
        }.getOrDefault(false)
    }

    external fun nativeProbeDevice(): String?

    external fun nativeMergeBurst(
        framePaths: Array<String>,
        anchorIndex: Int,
        rawWidth: Int,
        rawHeight: Int,
        cfaArrangement: Int,
        blackLevel: FloatArray,
        whiteLevel: Int,
        wbGains: FloatArray,
        ccm: FloatArray,
        jpegOrientation: Int,
        isFront: Boolean,
        scale: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        outBitmap: Bitmap,
        outMergedRaw: ByteArray,
        progressCallback: VulkanProgressCallback?
    ): Int
}

/**
 * Stage B Vulkan Compute Hierarchical Lucas-Kanade (LK-R) MFSR 1x/2x Merge Engine.
 * Executes directly on GPU compute queues (e.g., Pixel 7 Mali-G710 MP7),
 * falling back transparently to [KotlinLinearBayerMergeEngine] if Vulkan is unavailable.
 */
class VulkanMfsrMergeEngine(
    private val fallbackEngine: RawBurstMergeEngine = KotlinLinearBayerMergeEngine()
) : RawBurstMergeEngine {

    val probedDeviceLabel: String? by lazy {
        if (!VulkanNativeBridge.libraryLoaded) null
        else runCatching { VulkanNativeBridge.nativeProbeDevice() }.getOrNull()
    }

    val isVulkanActive: Boolean
        get() = probedDeviceLabel != null

    override val name: String
        get() = probedDeviceLabel?.let { "Vulkan LK-R ($it)" } ?: fallbackEngine.name

    override suspend fun mergeBurst(
        bundleDir: File,
        manifest: BurstManifest,
        targetScale: MfsrScale,
        onProgress: (Float) -> Unit
    ): MergedRawOutput {
        if (!isVulkanActive) {
            return fallbackEngine.mergeBurst(bundleDir, manifest, targetScale, onProgress)
        }

        return withContext(Dispatchers.Default) {
            val anchorFilePath = BurstStorage.frameFile(bundleDir, manifest.anchorIndex).absolutePath
            val framePaths = (0 until manifest.frameCount)
                .map { BurstStorage.frameFile(bundleDir, it) }
                .filter { it.exists() && it.length() >= manifest.rawWidth.toLong() * manifest.rawHeight.toLong() * 2L }
                .map { it.absolutePath }

            if (framePaths.isEmpty()) {
                return@withContext fallbackEngine.mergeBurst(bundleDir, manifest, targetScale, onProgress)
            }

            val scale = targetScale.factor
            val outW = manifest.rawWidth * scale
            val outH = manifest.rawHeight * scale
            val rot = ((manifest.jpegOrientation % 360) + 360) % 360
            val uprightW = if (rot == 90 || rot == 270) outH else outW
            val uprightH = if (rot == 90 || rot == 270) outW else outH

            val targetAspect = AspectFrameMath.outputAspectFor(manifest.aspectRatio, uprightW, uprightH)
            val srcAspect = uprightW.toFloat() / max(1, uprightH).toFloat()
            val cropW: Int
            val cropH: Int
            if (abs(srcAspect - targetAspect) < 0.01f) {
                cropW = uprightW
                cropH = uprightH
            } else if (srcAspect > targetAspect) {
                cropH = uprightH
                cropW = (uprightH * targetAspect).roundToInt().coerceIn(2, uprightW)
            } else {
                cropW = uprightW
                cropH = (uprightW / targetAspect).roundToInt().coerceIn(2, uprightH)
            }
            val cropLeft = ((uprightW - cropW) / 2).coerceIn(0, uprightW - cropW)
            val cropTop = ((uprightH - cropH) / 2).coerceIn(0, uprightH - cropH)

            var outBmp: Bitmap? = null
            try {
                outBmp = Bitmap.createBitmap(cropW, cropH, Bitmap.Config.ARGB_8888)
                val mergedRaw = ByteArray(manifest.rawWidth * manifest.rawHeight * 2)
                val anchorIdx = framePaths.indexOf(anchorFilePath).takeIf { it >= 0 } ?: framePaths.lastIndex

                val usedFrames = VulkanNativeBridge.nativeMergeBurst(
                    framePaths = framePaths.toTypedArray(),
                    anchorIndex = anchorIdx,
                    rawWidth = manifest.rawWidth,
                    rawHeight = manifest.rawHeight,
                    cfaArrangement = manifest.cfaArrangement,
                    blackLevel = manifest.blackLevel,
                    whiteLevel = manifest.whiteLevel,
                    wbGains = manifest.wbGains,
                    ccm = manifest.ccm,
                    jpegOrientation = rot,
                    isFront = manifest.isFront,
                    scale = scale,
                    cropLeft = cropLeft,
                    cropTop = cropTop,
                    cropWidth = cropW,
                    cropHeight = cropH,
                    outBitmap = outBmp,
                    outMergedRaw = mergedRaw,
                    progressCallback = VulkanProgressCallback { p -> onProgress(p) }
                )

                if (usedFrames <= 0) {
                    throw IllegalStateException("VULKAN_RETURNED_$usedFrames")
                }

                MergedRawOutput(
                    colorBitmap = outBmp,
                    mergedRawBytes = mergedRaw,
                    mergedWidth = cropW,
                    mergedHeight = cropH,
                    usedFrames = usedFrames,
                    anchorDngFile = BurstStorage.anchorDngFile(bundleDir).takeIf { it.exists() }
                )
            } catch (t: Throwable) {
                outBmp?.recycle()
                Log.w("VulkanMfsrMergeEngine", "Vulkan merge failed, falling back to Kotlin engine", t)
                fallbackEngine.mergeBurst(bundleDir, manifest, targetScale, onProgress)
            }
        }
    }
}
