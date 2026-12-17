// Sizes the work of moving Leaf's editing engine to PdfBox-Android: copies every engine file with the PDFBox package renamed,
// compiles it against PdfBox-Android (PDFBox 2.0 API, no java.awt) and the errors show what has to change. Never shipped.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.leaf.portcheck"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets["main"].java.srcDir("../../../pdf-core/src/main/kotlin")
    sourceSets["main"].java.srcDir(layout.buildDirectory.dir("portedEngine").get().asFile)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val portEngine by tasks.registering(Copy::class) {
    from("../../../pdf-engine-jvm/src/main/kotlin")
    // PDFium on the desktop is reached through the desktop jar: left out here, the phone gets its own
    exclude("**/PdfiumNative.kt", "**/PdfiumView.kt")
    into(layout.buildDirectory.dir("portedEngine"))
    filter { line -> line.replace("org.apache.pdfbox", "com.tom_roush.pdfbox") }
}
tasks.named("preBuild") { dependsOn(portEngine) }

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.84")
    implementation("org.bouncycastle:bcprov-jdk18on:1.84")
}
