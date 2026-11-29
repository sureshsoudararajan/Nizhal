plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt.android) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.cyclonedx.bom)
}

subprojects {
    tasks.withType<Test>().configureEach {
        // Hilt generates unit-test artifacts in every Android module; only fail on empty discovery
        // when a module actually defines unit test sources.
        val hasTestSources = file("src/test/java").exists() || file("src/test/kotlin").exists()
        if (!hasTestSources) {
            failOnNoDiscoveredTests.set(false)
        }
    }
}
