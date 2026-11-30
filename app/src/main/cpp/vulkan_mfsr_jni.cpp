#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>

#include <cstring>
#include <string>
#include <vector>

#include "vulkan_mfsr_engine.h"

#define LOG_TAG "MonoLensVulkanJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_monolens_nativepro_raw_VulkanNativeBridge_nativeProbeDevice(
    JNIEnv* env,
    jobject /* thiz */
) {
    const auto probe = monolens::probeVulkanComputeDevice();
    if (!probe.supported) {
        return nullptr;
    }
    const uint32_t major = (probe.apiVersion >> 22) & 0x7Fu;
    const uint32_t minor = (probe.apiVersion >> 12) & 0x3FFu;
    std::string label = probe.deviceName + " (Vulkan " + std::to_string(major) + "." + std::to_string(minor) + ")";
    return env->NewStringUTF(label.c_str());
}

JNIEXPORT jint JNICALL
Java_com_monolens_nativepro_raw_VulkanNativeBridge_nativeMergeBurst(
    JNIEnv* env,
    jobject /* thiz */,
    jobjectArray framePathsArr,
    jint anchorIndex,
    jint rawWidth,
    jint rawHeight,
    jint cfaArrangement,
    jfloatArray blackLevelArr,
    jint whiteLevel,
    jfloatArray wbGainsArr,
    jfloatArray ccmArr,
    jint jpegOrientation,
    jboolean isFront,
    jint scale,
    jint cropLeft,
    jint cropTop,
    jint cropWidth,
    jint cropHeight,
    jobject outBitmap,
    jbyteArray outMergedRawArr,
    jobject progressCallback
) {
    if (!framePathsArr || !blackLevelArr || !wbGainsArr || !ccmArr || !outBitmap || !outMergedRawArr) {
        return -1;
    }

    const jsize numFrames = env->GetArrayLength(framePathsArr);
    std::vector<std::string> framePaths;
    framePaths.reserve(static_cast<size_t>(numFrames));
    for (jsize i = 0; i < numFrames; ++i) {
        auto jStr = static_cast<jstring>(env->GetObjectArrayElement(framePathsArr, i));
        if (jStr) {
            const char* cStr = env->GetStringUTFChars(jStr, nullptr);
            if (cStr) {
                framePaths.emplace_back(cStr);
                env->ReleaseStringUTFChars(jStr, cStr);
            }
            env->DeleteLocalRef(jStr);
        }
    }

    monolens::MfsrParams params;
    params.rawWidth = static_cast<uint32_t>(rawWidth);
    params.rawHeight = static_cast<uint32_t>(rawHeight);
    params.cfaArrangement = static_cast<uint32_t>(cfaArrangement);
    params.whiteLevel = static_cast<uint32_t>(whiteLevel);
    params.scale = static_cast<uint32_t>(scale == 2 ? 2 : 1);
    params.anchorIndex = static_cast<uint32_t>(std::max(0, anchorIndex));
    params.jpegOrientation = jpegOrientation;
    params.isFront = (isFront == JNI_TRUE);
    params.cropLeft = static_cast<uint32_t>(std::max(0, cropLeft));
    params.cropTop = static_cast<uint32_t>(std::max(0, cropTop));
    params.cropWidth = static_cast<uint32_t>(std::max(1, cropWidth));
    params.cropHeight = static_cast<uint32_t>(std::max(1, cropHeight));

    if (env->GetArrayLength(blackLevelArr) >= 4) {
        env->GetFloatArrayRegion(blackLevelArr, 0, 4, params.blackLevel);
    }
    if (env->GetArrayLength(wbGainsArr) >= 4) {
        env->GetFloatArrayRegion(wbGainsArr, 0, 4, params.wbGains);
    }
    if (env->GetArrayLength(ccmArr) >= 9) {
        env->GetFloatArrayRegion(ccmArr, 0, 9, params.ccm);
    }

    AndroidBitmapInfo bmpInfo {};
    if (AndroidBitmap_getInfo(env, outBitmap, &bmpInfo) != ANDROID_BITMAP_RESULT_SUCCESS ||
        bmpInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        bmpInfo.width != params.cropWidth ||
        bmpInfo.height != params.cropHeight) {
        LOGE("Invalid output Bitmap format or dimensions");
        return -2;
    }

    const size_t expectedRawBytes = static_cast<size_t>(params.rawWidth) * params.rawHeight * 2ull;
    if (static_cast<size_t>(env->GetArrayLength(outMergedRawArr)) < expectedRawBytes) {
        LOGE("outMergedRawArr too small");
        return -3;
    }

    void* bmpPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, outBitmap, &bmpPixels) != ANDROID_BITMAP_RESULT_SUCCESS || !bmpPixels) {
        LOGE("AndroidBitmap_lockPixels failed");
        return -4;
    }

    jmethodID onProgMethod = nullptr;
    if (progressCallback != nullptr) {
        jclass cbCls = env->GetObjectClass(progressCallback);
        if (cbCls) {
            onProgMethod = env->GetMethodID(cbCls, "onProgress", "(F)V");
            env->DeleteLocalRef(cbCls);
        }
    }

    std::vector<uint8_t> mergedRawBuf(expectedRawBytes);
    int32_t usedFrames = 0;
    std::string errMsg;

    const bool ok = monolens::runVulkanMfsrMerge(
        framePaths,
        params,
        static_cast<uint8_t*>(bmpPixels),
        bmpInfo.stride,
        mergedRawBuf.data(),
        usedFrames,
        errMsg,
        [&](float p) {
            if (progressCallback != nullptr && onProgMethod != nullptr) {
                env->CallVoidMethod(progressCallback, onProgMethod, static_cast<jfloat>(p));
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                }
            }
        }
    );

    AndroidBitmap_unlockPixels(env, outBitmap);

    if (!ok) {
        LOGE("Vulkan MFSR failed: %s", errMsg.c_str());
        jclass rtEx = env->FindClass("java/lang/RuntimeException");
        if (rtEx) {
            env->ThrowNew(rtEx, errMsg.c_str());
            env->DeleteLocalRef(rtEx);
        }
        return -5;
    }

    env->SetByteArrayRegion(
        outMergedRawArr,
        0,
        static_cast<jsize>(expectedRawBytes),
        reinterpret_cast<const jbyte*>(mergedRawBuf.data())
    );
    return static_cast<jint>(usedFrames);
}

} // extern "C"
