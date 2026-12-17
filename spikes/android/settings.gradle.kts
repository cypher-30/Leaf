// Phone spike (Phase B, 2026-12-17): its own Gradle build, so nothing here can break the Windows build or packageMsi.
// Versions copied from the Kumbuka project, which already resolve from this machine's Gradle cache.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("com.github.adaptech-cz.Tesseract4Android") } }
    }
}

rootProject.name = "LeafPhoneSpike"
include(":app", ":port-check")
