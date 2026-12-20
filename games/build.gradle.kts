// The built-in games and the standard library they share, written in Lua like any custom game.
plugins {
    id("wayfare.kmp-library")
    id("wayfare.bundled-lua")
    id("wayfare.lua-tests")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
        }
        jvmTest.dependencies {
            implementation(project(":lua"))
        }
    }
}

bundledLua {
    packageName.set("dev.letsmoe.wayfare.games")
    objectName.set("GamesLua")
}
