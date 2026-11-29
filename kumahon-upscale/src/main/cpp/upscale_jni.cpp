// Real-CUGAN 2x on ncnn (Vulkan when the device has it, CPU otherwise).
// The tiling follows process_cpu() of nihui/realcugan-ncnn-vulkan (MIT): each tile is cut with 18 px of
// context, mirrored at the page border, and the net returns exactly the tile at twice the size.
#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <mutex>

#include "gpu.h"
#include "layer.h"
#include "net.h"

#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "KumahonUpscale", __VA_ARGS__)

namespace {

const int SCALE = 2;
const int PREPADDING = 18; // what the 2x models need
// ponytail: tiles are processed independently (the reference's "syncgap 0"). On a test page the tone difference
// between tiles was about 1/255; if seams ever show, feed the averaged gap0..gap3 blobs like the reference does.
const int TILE = 200;

std::mutex g_lock;
ncnn::Net* g_net = nullptr;
int g_model = -1;

// Bitmap lock that always unlocks.
struct Pixels {
    JNIEnv* env;
    jobject bitmap;
    AndroidBitmapInfo info{};
    void* data = nullptr;
    Pixels(JNIEnv* e, jobject b) : env(e), bitmap(b) {
        if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
            AndroidBitmap_lockPixels(env, bitmap, &data) != ANDROID_BITMAP_RESULT_SUCCESS) {
            data = nullptr;
        }
    }
    ~Pixels() {
        if (data) AndroidBitmap_unlockPixels(env, bitmap);
    }
};

} // namespace

extern "C" {

// Loads the model `model` (any id the caller chooses) from the assets, unless it is the loaded one.
// Returns 1 = runs on the GPU, 0 = runs on the CPU, -1 = the model could not be loaded.
JNIEXPORT jint JNICALL
Java_kumahon_upscale_Upscaler_nativeLoad(JNIEnv* env, jobject, jobject assetManager, jint model, jstring paramPath, jstring binPath) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (g_net && g_model == model) return g_net->opt.use_vulkan_compute ? 1 : 0;

    delete g_net;
    g_net = nullptr;
    g_model = -1;

    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);
    // A software Vulkan driver (emulators) is far slower than ncnn's own CPU code.
    const bool gpu = ncnn::get_gpu_count() > 0 && ncnn::get_gpu_info(0).type() != 3;

    ncnn::Net* net = new ncnn::Net;
    net->opt.use_vulkan_compute = gpu;
    net->opt.use_fp16_packed = true;
    net->opt.use_fp16_storage = gpu;
    net->opt.use_fp16_arithmetic = false;
    net->opt.use_int8_storage = true;

    const char* param = env->GetStringUTFChars(paramPath, nullptr);
    const char* bin = env->GetStringUTFChars(binPath, nullptr);
    const bool ok = net->load_param(mgr, param) == 0 && net->load_model(mgr, bin) == 0;
    env->ReleaseStringUTFChars(paramPath, param);
    env->ReleaseStringUTFChars(binPath, bin);
    if (!ok) {
        LOGW("model %d could not be loaded", model);
        delete net;
        return -1;
    }
    g_net = net;
    g_model = model;
    return gpu ? 1 : 0;
}

// src and dst are ARGB_8888 bitmaps, dst exactly twice the size of src. Returns 0 on success.
JNIEXPORT jint JNICALL
Java_kumahon_upscale_Upscaler_nativeProcess(JNIEnv* env, jobject, jobject srcBitmap, jobject dstBitmap) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (!g_net) return -1;

    Pixels src(env, srcBitmap);
    Pixels dst(env, dstBitmap);
    if (!src.data || !dst.data) return -2;
    const int w = (int)src.info.width;
    const int h = (int)src.info.height;
    if ((int)dst.info.width != w * SCALE || (int)dst.info.height != h * SCALE) return -3;

    const int xtiles = (w + TILE - 1) / TILE;
    const int ytiles = (h + TILE - 1) / TILE;

    for (int yi = 0; yi < ytiles; yi++) {
        const int tile_h = std::min((yi + 1) * TILE, h) - yi * TILE;
        const int pad_bottom_want = PREPADDING + (tile_h + 1) / 2 * 2 - tile_h; // the net wants an even size
        const int y0 = std::max(yi * TILE - PREPADDING, 0);
        const int y1 = std::min((yi + 1) * TILE + pad_bottom_want, h);

        for (int xi = 0; xi < xtiles; xi++) {
            const int tile_w = std::min((xi + 1) * TILE, w) - xi * TILE;
            const int pad_right_want = PREPADDING + (tile_w + 1) / 2 * 2 - tile_w;
            const int x0 = std::max(xi * TILE - PREPADDING, 0);
            const int x1 = std::min((xi + 1) * TILE + pad_right_want, w);

            ncnn::Mat in = ncnn::Mat::from_pixels_roi(
                (const unsigned char*)src.data, ncnn::Mat::PIXEL_RGBA2RGB, w, h, (int)src.info.stride,
                x0, y0, x1 - x0, y1 - y0);
            const float norm[3] = {1 / 255.f, 1 / 255.f, 1 / 255.f};
            in.substract_mean_normalize(nullptr, norm);

            // What the page could not give as context is mirrored.
            const int pad_top = std::max(PREPADDING - yi * TILE, 0);
            const int pad_bottom = std::max(std::min((yi + 1) * TILE + pad_bottom_want - h, pad_bottom_want), 0);
            const int pad_left = std::max(PREPADDING - xi * TILE, 0);
            const int pad_right = std::max(std::min((xi + 1) * TILE + pad_right_want - w, pad_right_want), 0);
            ncnn::Mat padded;
            ncnn::copy_make_border(in, padded, pad_top, pad_bottom, pad_left, pad_right, ncnn::BORDER_REFLECT, 0.f, g_net->opt);

            ncnn::Mat out;
            {
                ncnn::Extractor ex = g_net->create_extractor();
                if (ex.input("in0", padded) != 0 || ex.extract("out0", out) != 0) return -4;
            }
            if (out.w < tile_w * SCALE || out.h < tile_h * SCALE || out.c != 3) {
                LOGW("tile %d,%d: got %dx%dx%d, wanted %dx%d", xi, yi, out.w, out.h, out.c, tile_w * SCALE, tile_h * SCALE);
                return -5;
            }

            // Odd tile sizes come back one pixel larger: keep the tile itself.
            ncnn::Mat tile;
            ncnn::copy_cut_border(out, tile, 0, out.h - tile_h * SCALE, 0, out.w - tile_w * SCALE, g_net->opt);
            const float mean[3] = {-0.5f / 255.f, -0.5f / 255.f, -0.5f / 255.f}; // (v + 0.5/255) * 255 = v * 255 + 0.5
            const float scale255[3] = {255.f, 255.f, 255.f};
            tile.substract_mean_normalize(mean, scale255);

            unsigned char* out_pixels = (unsigned char*)dst.data +
                (size_t)yi * TILE * SCALE * dst.info.stride + (size_t)xi * TILE * SCALE * 4;
            tile.to_pixels(out_pixels, ncnn::Mat::PIXEL_RGB2RGBA, (int)dst.info.stride);
        }
    }
    return 0;
}

} // extern "C"
