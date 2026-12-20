// The game engine: event log, ordering, fold, timers and the protocol to the Lua rules.
// Depends on no other Wayfare module, so transport, storage and UI can change without touching it.
plugins {
    id("wayfare.kmp-library")
    id("wayfare.bundled-lua")
}

kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation(libs.kotest.property)
        }
    }
}

bundledLua {
    packageName.set("dev.letsmoe.wayfare.engine")
    objectName.set("EngineLua")
}
