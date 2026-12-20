// Formatting (ktlint) and static analysis (detekt) for every Kotlin module.
// `./gradlew check` runs both, so style never has to come up in review.
plugins {
    id("org.jlleitschuh.gradle.ktlint")
    id("dev.detekt")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

ktlint {
    version.set(catalog.findVersion("ktlint").get().requiredVersion)
    filter {
        exclude { it.file.path.contains("/build/") }
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    parallel = true
}

// In Kotlin Multiplatform modules the plain `detekt` task has no sources; analysis runs per source
// set. Make `check` run all of them.
tasks.matching { it.name == "check" }.configureEach {
    dependsOn(
        tasks.matching { task ->
            task.name.startsWith("detekt") && task.name.endsWith("SourceSet") && !task.name.contains("Baseline")
        },
    )
}

// Generated sources (such as the bundled Lua) are not ours to lint.
tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    exclude { it.file.path.contains("/build/") }
}
