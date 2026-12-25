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
    }
}

rootProject.name = "carrom"

// :core  pure Kotlin: simulation, rules, protocol, match flow. No Android imports.
// :net   pure Kotlin: the iroh transport, shared by the app and the test peer.
// :peer  JVM command-line player used to test against a phone or emulator.
// :app   the Android app.
include(":core", ":net", ":peer", ":app")
