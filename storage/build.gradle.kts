// The phone's database: games, their signed events, team keys, the outbox. SQLDelight, so the same
// queries run on Android now and on iOS later.
plugins {
    id("wayfare.kmp-library")
    alias(libs.plugins.sqldelight)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":session"))
            implementation(libs.sqldelight.runtime)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.android.driver)
        }
        jvmMain.dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
        jvmTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.secp256k1.kmp.jni.jvm)
        }
    }
}

sqldelight {
    databases {
        create("WayfareDatabase") {
            packageName.set("dev.letsmoe.wayfare.storage.db")
        }
    }
}
