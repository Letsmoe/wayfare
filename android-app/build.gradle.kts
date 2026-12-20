// The Android app: platform pieces (location service, notifications, Keystore, camera, deep links)
// around the shared UI and session.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("wayfare.lint")
}

// Release signing: pass -Pwayfare.keystore=/path and set WAYFARE_KEYSTORE_PASSWORD, WAYFARE_KEY_ALIAS
// and WAYFARE_KEY_PASSWORD. Without it, release builds are signed with the debug key (CONTRIBUTING.md).
val releaseKeystore = providers.gradleProperty("wayfare.keystore").orNull

android {
    namespace = "dev.letsmoe.wayfare.app"
    // maplibre-compose 0.21 requires the 37.2 minor API level.
    compileSdk {
        version =
            release(
                libs.versions.android.compileSdk
                    .get()
                    .toInt(),
            ) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "dev.letsmoe.wayfare"
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.android.targetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("WAYFARE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WAYFARE_KEY_ALIAS")
                keyPassword = System.getenv("WAYFARE_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1,INDEX.LIST,versions/9/OSGI-INF/MANIFEST.MF}" }
}

kotlin {
    jvmToolchain(21)
    compilerOptions { allWarningsAsErrors.set(true) }
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":session"))
    implementation(project(":storage"))
    implementation(project(":lua"))
    implementation(libs.androidx.activity.compose)
    // The QR scanner's screen; the rest of the UI comes from :ui.
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.sqldelight.android.driver)
    implementation(libs.maplibre.compose.runtime.opengl.android)
}
