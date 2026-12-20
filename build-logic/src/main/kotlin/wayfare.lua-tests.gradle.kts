// For modules whose JVM tests run real Lua rules: build the host Lua library first and tell the
// tests where it is (see :lua's compileHostLibrary).
tasks.withType<Test>().configureEach {
    dependsOn(":lua:compileHostLibrary")
    systemProperty("wayfare.lua.library", rootProject.file("lua/build/native/libwayfare_lua.so").absolutePath)
}
