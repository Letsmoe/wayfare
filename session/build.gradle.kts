// One running game on this phone: identity, keys, sync over Nostr, presence, automatic actions,
// and the typed screen model the UI draws. Platform pieces (location, storage, notifications)
// come in through interfaces.
plugins {
    id("wayfare.kmp-library")
    alias(libs.plugins.kotlin.serialization)
    id("wayfare.lua-tests")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
            api(project(":games"))
            api(project(":nostr"))
            api(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.client.core)
            implementation(libs.kotlinx.serialization.json)
        }
        // Compression through java.util.zip, shared by Android and the desktop JVM.
        val jvmShared by creating { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(jvmShared)
        androidMain.get().dependsOn(jvmShared)
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(project(":lua"))
            implementation(libs.ktor.client.cio)
            implementation(libs.ktor.client.mock)
            implementation(libs.secp256k1.kmp.jni.jvm)
        }
    }
}

// Opt-in game over real public relays: ./gradlew :session:jvmTest -Dwayfare.realRelays=true
val realRelays = providers.systemProperty("wayfare.realRelays")
tasks.withType<Test>().configureEach {
    realRelays.orNull?.let { systemProperty("wayfare.realRelays", it) }
}
