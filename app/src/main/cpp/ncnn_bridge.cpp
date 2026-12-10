// SPDX-License-Identifier: AGPL-3.0
// 修改自 hhoao/huji（AGPL-3.0），2026-12 移植为 Android JNI。见根目录 NOTICE。
#include <jni.h>
#include <string>
#include <vector>
#include <cstring>
#include <android/bitmap.h>
#include <android/log.h>

#include "ncnn/net.h"

#define LOG_TAG "ncnn_bridge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_badmintonclips_nativebridge_NcnnClassifier_nativeCreate(
        JNIEnv *env, jobject thiz, jstring paramPath, jstring binPath, jint numThreads) {
    const char *param = env->GetStringUTFChars(paramPath, nullptr);
    const char *bin = env->GetStringUTFChars(binPath, nullptr);

    auto *net = new ncnn::Net();
    net->opt.use_vulkan_compute = false;
    net->opt.num_threads = numThreads;

    int ret = net->load_param(param);
    if (ret != 0) {
        LOGE("load_param failed: %d", ret);
        env->ReleaseStringUTFChars(paramPath, param);
        env->ReleaseStringUTFChars(binPath, bin);
        delete net;
        return 0;
    }
    ret = net->load_model(bin);
    if (ret != 0) {
        LOGE("load_model failed: %d", ret);
        env->ReleaseStringUTFChars(paramPath, param);
        env->ReleaseStringUTFChars(binPath, bin);
        delete net;
        return 0;
    }

    env->ReleaseStringUTFChars(paramPath, param);
    env->ReleaseStringUTFChars(binPath, bin);
    return reinterpret_cast<jlong>(net);
}

JNIEXPORT jfloatArray JNICALL
Java_com_badmintonclips_nativebridge_NcnnClassifier_nativePredictBitmap(
        JNIEnv *env, jobject thiz, jlong handle, jobject bitmap, jint size) {
    auto *net = reinterpret_cast<ncnn::Net *>(handle);
    if (net == nullptr) return nullptr;

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) < 0) return nullptr;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        LOGE("unsupported bitmap format: %d", info.format);
        return nullptr;
    }

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) < 0) return nullptr;

    const int w = info.width;
    const int h = info.height;

    // Mirror large_model_service.py: Resize(short=size, long=int truncation) -> CenterCrop(size)
    int resizedW, resizedH;
    if (w < h) {
        resizedW = size;
        resizedH = static_cast<int>(static_cast<double>(size) * h / w);
    } else {
        resizedW = static_cast<int>(static_cast<double>(size) * w / h);
        resizedH = size;
    }
    const int cropX = (resizedW - size) / 2;
    const int cropY = (resizedH - size) / 2;

    ncnn::Mat input = ncnn::Mat::from_pixels_resize(
            static_cast<const unsigned char *>(pixels), ncnn::Mat::PIXEL_RGBA2RGB,
            w, h, resizedW, resizedH);

    AndroidBitmap_unlockPixels(env, bitmap);

    // CenterCrop into a size x size Mat
    ncnn::Mat cropped(size, size, 3);
    for (int c = 0; c < 3; c++) {
        const float *src = input.channel(c);
        float *dst = cropped.channel(c);
        for (int y = 0; y < size; y++) {
            const float *srcRow = src + (y + cropY) * resizedW + cropX;
            float *dstRow = dst + y * size;
            memcpy(dstRow, srcRow, static_cast<size_t>(size) * sizeof(float));
        }
    }

    // /255.0 to mirror PIL ToTensor
    for (int c = 0; c < 3; c++) {
        float *p = cropped.channel(c);
        for (int i = 0; i < size * size; i++) p[i] /= 255.0f;
    }

    ncnn::Extractor ex = net->create_extractor();
    ex.input("in0", cropped);
    ncnn::Mat out;
    if (ex.extract("out0", out) != 0) {
        LOGE("extract out0 failed");
        return nullptr;
    }

    const int count = out.w;
    auto *result = env->NewFloatArray(count);
    std::vector<float> buf(static_cast<size_t>(count));
    const float *ptr = out;
    for (int i = 0; i < count; i++) buf[i] = ptr[i];
    env->SetFloatArrayRegion(result, 0, count, buf.data());
    return result;
}

JNIEXPORT void JNICALL
Java_com_badmintonclips_nativebridge_NcnnClassifier_nativeRelease(
        JNIEnv *env, jobject thiz, jlong handle) {
    auto *net = reinterpret_cast<ncnn::Net *>(handle);
    delete net;
}

} // extern "C"
