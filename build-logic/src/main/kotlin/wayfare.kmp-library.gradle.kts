import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// A shared Kotlin Multiplatform library: common code, compiled for Android and for the JVM.
// The JVM target runs the unit tests and the simulator on a desktop or CI machine.
// iOS targets are added here once the iOS app exists (see ARCHITECTURE.md).
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("wayfare.lint")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    jvmToolchain(21)

    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    android {
        namespace = "dev.letsmoe.wayfare." + project.name.replace("-", ".")
        // maplibre-compose 0.21 requires the 37.2 minor API level, as does android-app.
        compileSdk {
            version = release(catalog.findVersion("android-compileSdk").get().requiredVersion.toInt()) { minorApiLevel = 2 }
        }
        minSdk = catalog.findVersion("android-minSdk").get().requiredVersion.toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    compilerOptions {
        allWarningsAsErrors.set(true)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
