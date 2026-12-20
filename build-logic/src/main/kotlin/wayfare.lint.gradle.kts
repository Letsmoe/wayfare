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
