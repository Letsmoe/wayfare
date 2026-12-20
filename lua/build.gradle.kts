import org.gradle.internal.os.OperatingSystem

// The Lua interpreter behind the engine's ScriptHost: Lua 5.5.1 in C, behind a JNI binding on
// Android and the desktop JVM. An iOS target would bind the same C code through cinterop.
plugins {
    id("wayfare.kmp-library")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
        }
        // JNI Kotlin shared by Android and the desktop JVM; they differ only in how the library loads.
        val jvmShared by creating { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(jvmShared)
        androidMain {
            dependsOn(jvmShared)
            dependencies { implementation(project(":lua-native-android")) }
        }
    }
}

// The desktop JVM (tests, simulator) loads a library built here from the same C sources.
val hostLibrary = layout.buildDirectory.file("native/libwayfare_lua.so")
val nativeSources = fileTree("native") { include("**/*.c", "**/*.h") }

val compileHostLibrary by tasks.registering(Exec::class) {
    description = "Compiles the Lua runtime as a JNI library for this machine"
    val os = OperatingSystem.current()
    check(os.isLinux || os.isMacOsX) { "building the Lua runtime needs Linux or macOS" }
    inputs.files(nativeSources)
    outputs.file(hostLibrary)
    val javaHome = File(System.getProperty("java.home"))
    val platformInclude = if (os.isMacOsX) "darwin" else "linux"
    val output = hostLibrary.get().asFile
    doFirst { output.parentFile.mkdirs() }
    commandLine(
        buildList {
            add(System.getenv("CC") ?: "cc")
            addAll(listOf("-O2", "-std=c99", "-Wall", "-Wextra", "-Werror", "-fPIC", "-shared", "-fvisibility=hidden"))
            add(if (os.isMacOsX) "-DLUA_USE_MACOSX" else "-DLUA_USE_LINUX")
            add("-I${file("native/lua-5.5.1")}")
            add("-I${javaHome.resolve("include")}")
            add("-I${javaHome.resolve("include/$platformInclude")}")
            listOf("lua_all.c", "wf_codec.c", "wf_runtime.c", "wf_jni.c").forEach { add(file("native/wayfare/$it").path) }
            add("-o")
            add(output.path)
            add("-lm")
        },
    )
}

tasks.withType<Test>().configureEach {
    dependsOn(compileHostLibrary)
    systemProperty("wayfare.lua.library", hostLibrary.get().asFile.absolutePath)
}

// Other modules' JVM tests (simulator, games) need the library path too.
val hostLibraryPath by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
}
artifacts.add(hostLibraryPath.name, hostLibrary) { builtBy(compileHostLibrary) }
