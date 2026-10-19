import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":ui-core"))
    implementation(project(":pdf-engine-jvm"))
}

compose.desktop {
    application {
        mainClass = "leaf.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Leaf"
            packageVersion = "0.1.0"
        }
    }
}

tasks.register<JavaExec>("catalogueShots") {
    group = "verification"
    mainClass.set("leaf.app.ShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/design/shots").asFile.absolutePath)
}

tasks.register<JavaExec>("readerShots") {
    group = "verification"
    mainClass.set("leaf.app.ReaderShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g")
    val pdf = (project.findProperty("pdf") as String?) ?: "spikes/testdata/text300.pdf"
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file(pdf).absolutePath)
}
