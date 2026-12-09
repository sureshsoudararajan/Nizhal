pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroup("cz.adaptech.tesseract4android")
            }
        }
    }
}

rootProject.name = "Nizhal"

include(":app")
include(":core:common")
include(":core:ui")
include(":core:database")
include(":core:datastore")
include(":core:media")
include(":core:security")
include(":feature:home")
include(":feature:albums")
include(":feature:viewer")
include(":feature:editor")
include(":feature:manager")
include(":feature:privacy")
include(":feature:metadata")
include(":feature:settings")
include(":feature:about")
include(":feature:deviceinfo")
