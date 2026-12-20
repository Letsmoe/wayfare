package dev.letsmoe.wayfare.lua

/**
 * On the desktop JVM the library is built by the `compileHostLibrary` Gradle task; its path comes
 * from the `wayfare.lua.library` system property, which the build sets for tests.
 */
internal actual fun loadNativeLibrary() {
    val path =
        checkNotNull(System.getProperty("wayfare.lua.library")) {
            "set -Dwayfare.lua.library to the path of libwayfare_lua (built by :lua:compileHostLibrary)"
        }
    System.load(path)
}
