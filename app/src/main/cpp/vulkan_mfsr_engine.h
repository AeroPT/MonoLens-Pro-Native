#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

namespace monolens {

struct MfsrParams {
    uint32_t rawWidth = 0;
    uint32_t rawHeight = 0;
    uint32_t cfaArrangement = 0; // 0=RGGB, 1=GRBG, 2=GBRG, 3=BGGR
    float blackLevel[4] = {64.f, 64.f, 64.f, 64.f};
    uint32_t whiteLevel = 1023;
    float wbGains[4] = {1.6f, 1.0f, 1.0f, 1.6f};
    float ccm[9] = {
        1.45f, -0.32f, -0.13f,
        -0.18f, 1.32f, -0.14f,
        -0.06f, -0.42f, 1.48f
    };
    uint32_t scale = 1; // 1 or 2
    uint32_t anchorIndex = 0;
    int32_t jpegOrientation = 90;
    bool isFront = false;
    uint32_t cropLeft = 0;
    uint32_t cropTop = 0;
    uint32_t cropWidth = 0;
    uint32_t cropHeight = 0;
};

struct VulkanDeviceProbe {
    bool supported = false;
    std::string deviceName;
    uint32_t apiVersion = 0;
    uint64_t maxStorageBufferRange = 0;
};

VulkanDeviceProbe probeVulkanComputeDevice();

/**
 * Executes Vulkan Compute Hierarchical Lucas-Kanade (LK-R) alignment +
 * linear 1x Bayer RAW16 merge + strip-based 1x/2x MFSR RGB reconstruction.
 * Streams final upright & cropped RGBA8 pixels directly into [outBitmapPixels]
 * (stride = cropWidth * 4 bytes, ANDROID_BITMAP_FORMAT_RGBA_8888) and writes
 * merged 1x RAW16 little-endian bytes into [outMergedRawBytes].
 */
bool runVulkanMfsrMerge(
    const std::vector<std::string>& framePaths,
    const MfsrParams& params,
    uint8_t* outBitmapPixels,
    uint32_t outBitmapStrideBytes,
    uint8_t* outMergedRawBytes,
    int32_t& outUsedFrames,
    std::string& outError,
    const std::function<void(float)>& onProgress
);

} // namespace monolens
