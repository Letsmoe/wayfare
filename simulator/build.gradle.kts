// A headless simulator: several virtual devices playing real games against an in-memory relay that
// drops, delays, duplicates and reorders events. Its tests are the convergence guarantees of the
// engine, and the end-to-end tests of the built-in games.
plugins {
    alias(libs.plugins.kotlin.jvm)
    id("wayfare.lint")
    id("wayfare.lua-tests")
}

kotlin {
    jvmToolchain(21)
    compilerOptions { allWarningsAsErrors.set(true) }
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":lua"))
    implementation(project(":games"))
    testImplementation(kotlin("test"))
    testImplementation(libs.kotest.property)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
