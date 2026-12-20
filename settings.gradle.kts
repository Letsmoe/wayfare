pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "wayfare"

include(
    ":engine",
    ":lua",
    ":lua-native-android",
    ":games",
    ":simulator",
    ":session",
    ":storage",
    ":nostr",
    ":ui",
    ":android-app",
)
