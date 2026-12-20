// Bundles src/commonMain/lua/**/*.lua into a generated Kotlin object (see BundleLuaTask).
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

interface BundledLuaExtension {
    val packageName: Property<String>
    val objectName: Property<String>
}

val bundledLua = extensions.create<BundledLuaExtension>("bundledLua")

val generatedDir = layout.buildDirectory.dir("generated/bundledLua")

val bundleLua = tasks.register<BundleLuaTask>("bundleLua") {
    luaDirectory.from(layout.projectDirectory.dir("src/commonMain/lua"))
    packageName.set(bundledLua.packageName)
    objectName.set(bundledLua.objectName)
    outputDirectory.set(generatedDir)
}

kotlin.sourceSets.named("commonMain") {
    kotlin.srcDir(bundleLua.map { it.outputDirectory })
}

// ktlint must not check generated code.
tasks.matching { it.name.startsWith("runKtlint") }.configureEach { dependsOn(bundleLua) }
