pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

rootProject.name = "Leaf"
include(":pdf-core", ":pdf-engine-jvm", ":ui-core", ":app-desktop")
// The phone app (Android), sharing pdf-core and the design tokens; added 2026-12-17
include(":pdf-engine-android", ":app-android")
