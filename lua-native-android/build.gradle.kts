// The Lua runtime's C code built per Android ABI with the NDK. It is a separate plain Android
// library because the Kotlin Multiplatform Android plugin cannot run CMake; it holds no Kotlin.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.letsmoe.wayfare.lua.nativelib"
    compileSdk =
        libs.versions.android.compileSdk
            .get()
            .toInt()
    ndkVersion = "29.0.14206865"
    defaultConfig {
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    externalNativeBuild {
        cmake { path = file("CMakeLists.txt") }
    }
}
