// The shared Compose Multiplatform UI: theme, screens, the standard widgets and the map wrapper.
// It talks to the app core only through the interfaces in :session, and to the phone through
// `Platform` (see platform/Platform.kt), which the Android app implements.
plugins {
    id("wayfare.kmp-library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":session"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            implementation(libs.compose.components.resources)
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)
            implementation(libs.jetbrains.navigation.compose)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.phosphor.icons)
            implementation(libs.maplibre.compose)
        }
        // The QR encoder is a Java library, so it lives in a source folder both JVM-based targets
        // compile. An intermediate source set would be tidier but would switch off the default
        // source set hierarchy.
        jvmMain {
            kotlin.srcDir("src/jvmAndroidMain/kotlin")
            dependencies { implementation(libs.qrcodegen) }
        }
        androidMain {
            kotlin.srcDir("src/jvmAndroidMain/kotlin")
            dependencies { implementation(libs.qrcodegen) }
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
