package dev.letsmoe.wayfare.lua

/** On Android the library ships in the APK, built by `:lua-native-android`. */
internal actual fun loadNativeLibrary() {
    System.loadLibrary("wayfare_lua")
}
