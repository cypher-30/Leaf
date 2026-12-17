import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties

plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(17) }

dependencies {
    // The modern Windows file chooser (WindowsPicker.kt) is opened through JNA; the same version Tess4J already brings.
    implementation("net.java.dev.jna:jna:5.19.1")
    implementation(project(":ui-core"))
    implementation(project(":pdf-engine-jvm"))
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // -PleafAppendFrom=0 makes every adding edit an appended (incremental) version (see pdf-engine-jvm)
    providers.gradleProperty("leafAppendFrom").orNull?.let { systemProperty("leaf.appendFrom", it) }
}

compose.desktop {
    application {
        mainClass = "leaf.app.MainKt"
        // The daemon JVM can be Android Studio's JBR, which has no jpackage. Package with a full JDK 17 instead:
        // JAVA_HOME, then leaf.jdk in local.properties, then an installed Microsoft JDK 17.
        val localJdk = File(rootDir, "local.properties").takeIf { it.exists() }
            ?.let { f -> Properties().also { p -> f.inputStream().use(p::load) }.getProperty("leaf.jdk") }
        val msJdk = File("C:/Program Files/Microsoft").listFiles { f -> f.name.startsWith("jdk-17") }?.firstOrNull()?.path
        listOfNotNull(System.getenv("JAVA_HOME"), localJdk, msJdk)
            .firstOrNull { File(it, "bin/jpackage.exe").exists() || File(it, "bin/jpackage").exists() }
            ?.let { javaHome = it }
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Leaf"
            // 0.1.<number of commits>: every build gets a higher version, so installing a newer Leaf replaces the installed one.
            packageVersion = "0.1." + (runCatching {
                providers.exec { commandLine("git", "rev-list", "--count", "HEAD"); workingDir = rootDir }.standardOutput.asText.get().trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: "0")
            // Helper programs (qpdf, Ghostscript, ghostxps, hunspell and dictionaries, DjVuLibre) travel with the app: libs/resources/common/tools becomes <app>/resources/tools. See libs/README.md.
            appResourcesRootDir.set(rootProject.layout.projectDirectory.dir("libs/resources"))
            // jdk.unsupported: sun.misc.Unsafe (native render buffer in PdfiumNative). jdk.crypto.ec and jdk.crypto.mscapi: certificate signatures and the Windows list of trusted issuers.
            modules("jdk.unsupported", "jdk.crypto.ec", "jdk.crypto.mscapi", "java.naming", "java.prefs", "java.sql", "java.instrument")
            licenseFile.set(rootProject.file("LICENSE"))
            description = "Leaf - a free PDF reader and editor"
            vendor = "Alvin Muriuki"
            copyright = "Free software under the GNU GPL 3.0"
            windows {
                iconFile.set(project.file("icons/leaf.ico"))
                // Installs for this Windows user only (no administrator needed), with a Start-menu entry and the choice of folder.
                perUserInstall = true
                menu = true
                menuGroup = "Leaf"
                // Desktop shortcut "Leaf" (the user chose the installed app over the old testing shortcut, 2026-11-22).
                shortcut = true
                dirChooser = true
                // Fixed for good: lets a newer installer replace an older Leaf instead of installing a second copy.
                upgradeUuid = "bb3a47bb-bda0-48d5-b5a1-9bf05b7c1185"
            }
            // F083: offers Leaf for .pdf files (Windows still lets the person choose the default app).
            fileAssociation(mimeType = "application/pdf", extension = "pdf", description = "PDF document", windowsIconFile = project.file("icons/leaf.ico"))
        }
    }
}

tasks.register<JavaExec>("catalogueShots") {
    group = "verification"
    mainClass.set("leaf.app.ShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/design/shots").asFile.absolutePath)
}

tasks.register<JavaExec>("openFlowCheck") {
    group = "verification"
    mainClass.set("leaf.app.OpenFlowCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(rootProject.file((project.findProperty("pdf") as String?) ?: "testdata/leaf-test-1-report.pdf").absolutePath)
}

tasks.register<JavaExec>("freezeCheck") {
    group = "verification"
    mainClass.set("leaf.app.FreezeCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g")
    args(rootProject.file((project.findProperty("pdf") as String?) ?: "spikes/testdata/scan120.pdf").absolutePath)
}

tasks.register<JavaExec>("scrollCheck") {
    group = "verification"
    mainClass.set("leaf.app.ScrollCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g", "-Dleaf.frameProbe=1")
    args(rootProject.file((project.findProperty("pdf") as String?) ?: "spikes/testdata/scan120.pdf").absolutePath)
}

tasks.register<JavaExec>("bench") {
    group = "verification"
    mainClass.set("leaf.app.BenchKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(rootProject.file((project.findProperty("pdf") as String?) ?: "testdata/leaf-test-1-report.pdf").absolutePath)
}

tasks.register<JavaExec>("readerShots") {
    group = "verification"
    mainClass.set("leaf.app.ReaderShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g")
    val pdf = (project.findProperty("pdf") as String?) ?: "spikes/testdata/text300.pdf"
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file(pdf).absolutePath)
}

tasks.register<JavaExec>("homeShots") {
    group = "verification"
    mainClass.set("leaf.app.HomeShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("splashShots") {
    group = "verification"
    mainClass.set("leaf.app.SplashShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath)
}

tasks.register<JavaExec>("warmCheck") {
    group = "verification"
    mainClass.set("leaf.app.WarmCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(rootProject.file("testdata/leaf-test-1-report.pdf").absolutePath, (project.findProperty("warm") as String?) ?: "no")
}

tasks.register<JavaExec>("settingsShots") {
    group = "verification"
    mainClass.set("leaf.app.SettingsShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("mergeShots") {
    group = "verification"
    mainClass.set("leaf.app.MergeShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("splitShots") {
    group = "verification"
    mainClass.set("leaf.app.SplitShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("compressShots") {
    group = "verification"
    mainClass.set("leaf.app.CompressShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("accessShots") {
    group = "verification"
    mainClass.set("leaf.app.AccessShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("menuShots") {
    group = "verification"
    mainClass.set("leaf.app.ContextMenuShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("recoveryShots") {
    group = "verification"
    mainClass.set("leaf.app.RecoveryShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath)
}

tasks.register<JavaExec>("printShots") {
    group = "verification"
    mainClass.set("leaf.app.PrintShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("batchShots") {
    group = "verification"
    mainClass.set("leaf.app.BatchShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("protectShots") {
    group = "verification"
    mainClass.set("leaf.app.ProtectShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("convertShots") {
    group = "verification"
    mainClass.set("leaf.app.ConvertShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("ocrShots") {
    group = "verification"
    mainClass.set("leaf.app.OcrShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("organiseShots") {
    group = "verification"
    mainClass.set("leaf.app.OrganiseShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

tasks.register<JavaExec>("contentsShots") {
    group = "verification"
    mainClass.set("leaf.app.ContentsShotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, rootProject.file("testdata").absolutePath)
}

// The test driver for AI agents (MCP over stdin/stdout). It cannot run through Gradle (Gradle's own output would corrupt the protocol),
// so this task writes build/agent/run-agent.cmd, which starts it directly with a scratch LEAF_DATA_DIR. See tools/agent/README.md.
tasks.register("writeAgentLauncher") {
    group = "verification"
    val classpath = sourceSets["main"].runtimeClasspath
    val repo = rootDir
    dependsOn("classes")
    doLast {
        val msJdk = File("C:/Program Files/Microsoft").listFiles { f -> f.name.startsWith("jdk-17") }?.firstOrNull()?.path
        val javaHome = listOfNotNull(msJdk, System.getenv("JAVA_HOME"), System.getProperty("java.home")).first { File(it, "bin/java.exe").exists() }
        val out = File(layout.buildDirectory.get().asFile, "agent").also { it.mkdirs() }
        File(out, "run-agent.cmd").writeText(
            "@echo off\r\nsetlocal\r\nset LEAF_DATA_DIR=%TEMP%\\leaf-agent-data\r\ncd /d \"${repo.absolutePath}\"\r\n" +
                "\"$javaHome\\bin\\java.exe\" -Xmx1g -cp \"${classpath.files.joinToString(";") { it.absolutePath }}\" leaf.app.agent.AgentServerKt\r\n",
        )
        println("wrote ${File(out, "run-agent.cmd")}")
    }
}

// The licence and the third-party notices travel inside the app (Settings > About shows them).
tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("LICENSE")) { into("legal") }
    from(rootProject.file("THIRD-PARTY-NOTICES.txt")) { into("legal") }
}

// Real-window check of the modern Windows file chooser (dialogs appear for about a second each; answered by window messages only).
tasks.register<JavaExec>("pickerCheck") {
    group = "verification"
    mainClass.set("leaf.app.PickerCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Sharpness check: the reader at 150% offscreen, page 1 on screen compared with PDFium's own picture (0 difference = drawn 1:1).
tasks.register<JavaExec>("sharpCheck") {
    group = "verification"
    mainClass.set("leaf.app.SharpCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g", "-Dleaf.pageProbe=1")
    environment("LEAF_SHOT_SCALE", System.getenv("LEAF_SHOT_SCALE") ?: "1.5")
    args(layout.projectDirectory.dir("../replica/clone-screens").asFile.absolutePath, (project.findProperty("pdf") as String?) ?: rootProject.file("testdata/leaf-test-1-report.pdf").absolutePath)
}
