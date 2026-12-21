// Real-CUGAN 2x on ncnn (Vulkan when the device has it, CPU otherwise).
// The tiling follows process_cpu() of nihui/realcugan-ncnn-vulkan (MIT): each tile is cut with 18 px of
// context, mirrored at the page border, and the net returns exactly the tile at twice the size.
#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <jni.h>
#include <sys/system_properties.h>

#include <algorithm>
#include <atomic>
#include <thread>
#include <chrono>
#include <cstdlib>
#include <mutex>
#include <string>

#include "gpu.h"
#include "layer.h"
#include "net.h"

#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "KumahonUpscale", __VA_ARGS__)

namespace {

const int SCALE = 2;
// ponytail: tiles are processed independently (no "syncgap" as in the reference's GPU path). On a test page the tone difference
// between tiles was about 1/255; if seams ever show, feed the averaged gap0..gap3 blobs like the reference does.
int TILE = 200;

// Tuning without a rebuild: `adb shell setprop debug.kumahon.upscale.<name> <n>`, read when a model is loaded.
int tuning(const char* name, int fallback) {
    char value[PROP_VALUE_MAX] = {0};
    return __system_property_get(name, value) > 0 ? atoi(value) : fallback;
}

std::mutex g_lock;
// While this time (steady clock, ms) is not reached no new tile is started: the GPU is left to the page turn.
std::atomic<long long> g_rest_until{0};

long long now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}
ncnn::Net* g_net = nullptr;
int g_model = -1;
std::string g_in, g_out;
int g_pad = 18;        // context a tile needs on every side
bool g_self_crop = true; // true: the net returns the tile only (Real-CUGAN, waifu2x); false: tile + context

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
Java_kumahon_upscale_Upscaler_nativeLoad(JNIEnv* env, jobject, jobject assetManager, jint model, jstring paramPath, jstring binPath,
                                         jstring inBlob, jstring outBlob, jint pad, jboolean selfCrop) {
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
    net->opt.use_fp16_arithmetic = gpu && tuning("debug.kumahon.upscale.fp16a", 0) == 1;
    TILE = std::clamp(tuning("debug.kumahon.upscale.tile", 200), 64, 1024);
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
    const char* in = env->GetStringUTFChars(inBlob, nullptr);
    const char* out = env->GetStringUTFChars(outBlob, nullptr);
    g_in = in;
    g_out = out;
    env->ReleaseStringUTFChars(inBlob, in);
    env->ReleaseStringUTFChars(outBlob, out);
    g_pad = pad;
    g_self_crop = selfCrop;
    g_net = net;
    g_model = model;
    return gpu ? 1 : 0;
}

// src and dst are ARGB_8888 bitmaps, dst exactly twice the size of src. Returns 0 on success.
JNIEXPORT jint JNICALL
Java_kumahon_upscale_Upscaler_nativeProcess(JNIEnv* env, jobject, jobject srcBitmap, jobject dstBitmap, jint seconds) {
    std::lock_guard<std::mutex> guard(g_lock);
    if (!g_net) return -1;

    Pixels src(env, srcBitmap);
    Pixels dst(env, dstBitmap);
    if (!src.data || !dst.data) return -2;
    const int w = (int)src.info.width;
    const int h = (int)src.info.height;
    if ((int)dst.info.width != w * SCALE || (int)dst.info.height != h * SCALE) return -3;

    const int PREPADDING = g_pad;
    // A page that is not done after this long is given up (seen: minutes without an end when the GPU was
    // not available to the app). Checked between tiles.
    auto give_up = std::chrono::steady_clock::now() + std::chrono::seconds(tuning("debug.kumahon.upscale.seconds", seconds));
    const int xtiles = (w + TILE - 1) / TILE;
    const int ytiles = (h + TILE - 1) / TILE;

    for (int yi = 0; yi < ytiles; yi++) {
        const int tile_h = std::min((yi + 1) * TILE, h) - yi * TILE;
        const int pad_bottom_want = PREPADDING + (tile_h + 1) / 2 * 2 - tile_h; // the net wants an even size
        const int y0 = std::max(yi * TILE - PREPADDING, 0);
        const int y1 = std::min((yi + 1) * TILE + pad_bottom_want, h);

        for (int xi = 0; xi < xtiles; xi++) {
            while (now_ms() < g_rest_until.load()) {
                std::this_thread::sleep_for(std::chrono::milliseconds(50));
                give_up += std::chrono::milliseconds(50);
            }
            const auto tile_start = std::chrono::steady_clock::now();
            if (tile_start > give_up) {
                LOGW("given up at tile %d,%d of %dx%d", xi, yi, xtiles, ytiles);
                return -6;
            }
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
            // A tile one pixel deep has nothing to mirror: ncnn would read before the row.
            const int border = (tile_w == 1 || tile_h == 1) ? ncnn::BORDER_REPLICATE : ncnn::BORDER_REFLECT;
            ncnn::copy_make_border(in, padded, pad_top, pad_bottom, pad_left, pad_right, border, 0.f, g_net->opt);

            ncnn::Mat out;
            {
                ncnn::Extractor ex = g_net->create_extractor();
                if (ex.input(g_in.c_str(), padded) != 0 || ex.extract(g_out.c_str(), out) != 0) return -4;
            }
            const int skip = g_self_crop ? 0 : PREPADDING * SCALE; // the context this net gives back
            if (out.w < skip + tile_w * SCALE || out.h < skip + tile_h * SCALE || out.c != 3) {
                LOGW("tile %d,%d: got %dx%dx%d, wanted %dx%d", xi, yi, out.w, out.h, out.c, tile_w * SCALE, tile_h * SCALE);
                return -5;
            }

            // Odd tile sizes come back one pixel larger: keep the tile itself.
            ncnn::Mat tile;
            ncnn::copy_cut_border(out, tile, skip, out.h - skip - tile_h * SCALE, skip, out.w - skip - tile_w * SCALE, g_net->opt);
            const float mean[3] = {-0.5f / 255.f, -0.5f / 255.f, -0.5f / 255.f}; // (v + 0.5/255) * 255 = v * 255 + 0.5
            const float scale255[3] = {255.f, 255.f, 255.f};
            tile.substract_mean_normalize(mean, scale255);

            unsigned char* out_pixels = (unsigned char*)dst.data +
                (size_t)yi * TILE * SCALE * dst.info.stride + (size_t)xi * TILE * SCALE * 4;
            tile.to_pixels(out_pixels, ncnn::Mat::PIXEL_RGB2RGBA, (int)dst.info.stride);

            // A slow tile says where a stuck page is stuck (a tile takes about 0.2 s on an Adreno 650).
            const long long ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - tile_start).count();
            if (ms > 2000) LOGW("tile %d,%d of %dx%d took %lld ms", xi, yi, xtiles, ytiles, ms);
        }
    }
    return 0;
}

// No new tile for the next `ms` milliseconds. Touches no ncnn state: any thread may call it.
JNIEXPORT void JNICALL
Java_kumahon_upscale_Upscaler_nativeRest(JNIEnv*, jobject, jint ms) {
    g_rest_until.store(now_ms() + ms);
}

// 1 when the device has a real GPU (not a software Vulkan driver). Call it on the worker thread only.
JNIEXPORT jboolean JNICALL
Java_kumahon_upscale_Upscaler_nativeHasGpu(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(g_lock);
    return ncnn::get_gpu_count() > 0 && ncnn::get_gpu_info(0).type() != 3;
}

} // extern "C"
