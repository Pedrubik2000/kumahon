plugins {
    id("mihon.library")
    kotlin("android")
}

android {
    namespace = "kumahon.upscale"
    ndkVersion = "29.0.14206865"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
        externalNativeBuild {
            cmake {
                // -O0 would make the CPU fallback (emulator, devices without Vulkan) several times slower.
                arguments += "-DCMAKE_BUILD_TYPE=Release"
                cppFlags("-std=c++17")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    androidTestImplementation(androidx.test.ext)
    androidTestImplementation("androidx.test:runner:1.7.0")
}
