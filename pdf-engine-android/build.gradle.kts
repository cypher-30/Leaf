// The phone's PDF engine: PDFium through pdfiumandroid (Apache 2.0) behind pdf-core's PdfView, so the phone and Windows share every
// interface and the pure page logic. The only phone module allowed to call PDFium. Editing (PdfBox-Android) joins in round 2.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "leaf.pdf.android"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // the shared test PDFs, for the tests that run on the phone
    sourceSets["androidTest"].assets.srcDir(rootProject.file("testdata/android"))
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val phoneTestPdfs by tasks.registering(Copy::class) {
    from(rootProject.file("testdata")) { include("leaf-test-1-report.pdf", "leaf-test-2-form.pdf", "leaf-test-3-scan.pdf", "leaf-test-5-limited.pdf", "leaf-test-11-password.pdf") }
    into(rootProject.file("testdata/android"))
}
tasks.named("preBuild") { dependsOn(phoneTestPdfs) }

dependencies {
    api(project(":pdf-core"))
    implementation("io.legere:pdfiumandroid:2.0.3")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(kotlin("test"))
}
