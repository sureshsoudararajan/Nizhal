plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt.android) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.cyclonedx.bom)
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
}

subprojects {
    apply(plugin = "dev.detekt")
    apply(plugin = "org.jlleitschuh.gradle.ktlint")

    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig.set(true)
        parallel.set(true)
        config.setFrom(rootProject.files("config/detekt/detekt.yml"))
        baseline.set(rootProject.file("config/detekt/baseline-${project.path.trim(':').replace(':', '-')}.xml"))
    }

    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        android.set(true)
        ignoreFailures.set(false)
        baseline.set(rootProject.file("config/ktlint/baseline-${project.path.trim(':').replace(':', '-')}.xml"))
    }

    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            lint {
                abortOnError = true
                checkReleaseBuilds = true
                lintConfig = rootProject.file("config/lint/lint.xml")
                error += setOf(
                    "HardcodedDebugMode",
                    "SetJavaScriptEnabled",
                    "AllowBackup",
                    "ExportedContentProvider",
                    "ExportedService",
                    "ExportedActivity",
                    "ExportedReceiver",
                    "TrustAllX509TrustManager",
                    "BadHostnameVerifier",
                    "StringFormatInvalid",
                    "StringFormatCount"
                )
            }
        }
    }

    tasks.withType<Test>().configureEach {
        // Hilt generates unit-test artifacts in every Android module; only fail on empty discovery
        // when a module actually defines unit test sources.
        val hasTestSources = file("src/test/java").exists() || file("src/test/kotlin").exists()
        if (!hasTestSources) {
            failOnNoDiscoveredTests.set(false)
        }
    }
}
