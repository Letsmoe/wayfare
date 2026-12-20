// The Nostr transport: relay pool, NIP-44 encryption, game envelope, outbox and backfill.
// It moves opaque bytes and knows nothing about game rules or the engine's types.
plugins {
    id("wayfare.kmp-library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    explicitApi()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.secp256k1.kmp)
            implementation(libs.vitorpamplona.crypto)
        }
        // The platform engines and the native secp256k1 libraries are per-target.
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.secp256k1.kmp.jni.jvm)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.secp256k1.kmp.jni.android)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
        }
    }
}

// Opt-in smoke test against real relays: ./gradlew :nostr:jvmTest -Dwayfare.realRelays=true
val realRelays = providers.systemProperty("wayfare.realRelays")
tasks.withType<Test>().configureEach {
    realRelays.orNull?.let { systemProperty("wayfare.realRelays", it) }
}
