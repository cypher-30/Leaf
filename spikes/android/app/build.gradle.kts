plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.leaf.spike"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.leaf.spike" // its own id: never clashes with a real Leaf app later
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "spike"
        ndk { abiFilters += listOf("arm64-v8a") } // the user's phone; keeps the APK small
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources { excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF") } }

    // pdf-core is pure Kotlin: compile its sources straight into the app to prove they run on Android unchanged
    sourceSets["main"].java.srcDir("../../../pdf-core/src/main/kotlin")
    // the test PDFs and the English OCR model, copied in by the task below
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("spikeAssets").get().asFile)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val spikeAssets by tasks.registering(Copy::class) {
    from("../../../testdata") { include("leaf-test-1-report.pdf", "leaf-test-2-form.pdf", "leaf-test-3-scan.pdf") }
    from("../../../pdf-engine-jvm/src/main/resources/tessdata") { include("eng.traineddata"); into("tessdata") }
    into(layout.buildDirectory.dir("spikeAssets"))
}
tasks.named("preBuild") { dependsOn(spikeAssets) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2026.08.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")

    // Candidates being proved (all Apache 2.0)
    implementation("io.legere:pdfiumandroid:2.0.3")                 // PDFium for Android with its own native layer
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")          // PDFBox 2.0 ported to Android (editing)
    implementation("com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.8.0") // Tesseract OCR
}
