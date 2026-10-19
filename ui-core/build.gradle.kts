plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(17) }

dependencies {
    api(compose.desktop.currentOs)
    api(compose.foundation)
    api(compose.runtime)
    api(compose.ui)
    api(compose.material) // only for Icon; every control is a Leaf component
    testImplementation(kotlin("test"))
}
