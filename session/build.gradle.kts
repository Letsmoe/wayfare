// One running game on this phone: identity, keys, sync over Nostr, presence, automatic actions,
// and the typed screen model the UI draws. Platform pieces (location, storage, notifications)
// come in through interfaces.
plugins {
    id("wayfare.kmp-library")
    id("wayfare.lua-tests")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
            api(project(":games"))
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
