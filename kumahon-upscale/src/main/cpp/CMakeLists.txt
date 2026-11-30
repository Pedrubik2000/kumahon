cmake_minimum_required(VERSION 3.22.1)
project("kumahon_upscale")

# ncnn (BSD-3-Clause), prebuilt for Android with Vulkan. Downloaded once into the module's .cxx-deps folder
# (shared by every ABI and build type) and checked against its hash.
include(FetchContent)
set(FETCHCONTENT_BASE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../.cxx-deps")
FetchContent_Declare(ncnn_sdk
    URL https://github.com/Tencent/ncnn/releases/download/20260113/ncnn-20260113-android-vulkan.zip
    URL_HASH SHA256=41944630a7b305b190e7caea4b405bc6d103c6383dc4988e9e85616058e3cccd
)
# Several ABIs can be configured at the same time.
file(LOCK "${FETCHCONTENT_BASE_DIR}/ncnn.lock" TIMEOUT 600)
FetchContent_GetProperties(ncnn_sdk)
if(NOT ncnn_sdk_POPULATED)
    FetchContent_Populate(ncnn_sdk)
endif()
file(LOCK "${FETCHCONTENT_BASE_DIR}/ncnn.lock" RELEASE)

set(ncnn_DIR "${ncnn_sdk_SOURCE_DIR}/${ANDROID_ABI}/lib/cmake/ncnn")
find_package(ncnn REQUIRED)

add_library(kumahon_upscale SHARED upscale_jni.cpp)
target_link_libraries(kumahon_upscale ncnn jnigraphics android log)
