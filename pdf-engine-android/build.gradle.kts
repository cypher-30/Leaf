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
        testInstrumentationRunner = "leaf.phonetest.LeafTestRunner"
        testInstrumentationRunnerArguments["listener"] = "leaf.phonetest.SlowTestWatch"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // Leaf's editing engine: the SAME source files as Windows (pdf-engine-jvm), copied in at build time with PDFBox's package renamed
    // to PdfBox-Android's. Files that need Windows-only parts are left out and replaced by phone versions in src/main/kotlin.
    sourceSets["main"].java.srcDir(layout.buildDirectory.dir("portedEngine").get().asFile)
    // the engine's own font (text boxes, stamps, page numbers), from the same folder Windows uses
    sourceSets["main"].resources.srcDir(layout.buildDirectory.dir("portedResources").get().asFile)
    // the shared test PDFs, for the tests that run on the phone
    sourceSets["androidTest"].assets.srcDir(rootProject.file("testdata/android"))
    // Windows' own engine tests for the round-2 kinds of edit, run on the phone through the same renaming as the engine
    sourceSets["androidTest"].java.srcDir(layout.buildDirectory.dir("portedTests").get().asFile)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val phoneTestPdfs by tasks.registering(Copy::class) {
    from(rootProject.file("testdata")) { include("leaf-test-*.pdf", "leaf-test-6-signer.pfx") }
    from(rootProject.file("pdf-engine-jvm/src/main/resources")) { include("fonts/*.ttf") } // a test reads the font file itself
    into(rootProject.file("testdata/android"))
}
tasks.named("preBuild") { dependsOn(phoneTestPdfs) }

/** Engine files that cannot run on a phone as they are; each has a phone version here or is not offered on the phone. */
val windowsOnly = listOf(
    "PdfiumNative.kt", "PdfiumView.kt", // PDFium on Windows: the phone has PdfiumAndroidView
    "PictureOverlay.kt", // a fix for how Windows PDFium draws form fields over pictures in Leaf's view
    "Platform.kt", // the phone has its own (src/main/kotlin/leaf/pdf/jvm/Platform.kt)
    "Printing.kt", // javax.print: the phone prints through Android's print screen (Later.kt)
    "Ocr.kt", "PageOrientation.kt", // Tess4J: the phone has its own, on Tesseract4Android (src/main/kotlin/leaf/pdf/jvm)
)

val portedEngine by tasks.registering(Sync::class) {
    from(rootProject.file("pdf-engine-jvm/src/main/kotlin")) { exclude(windowsOnly.map { "**/$it" }) }
    into(layout.buildDirectory.dir("portedEngine"))
    inputs.file(project.buildFile) // Gradle does not track the text filters below: a changed filter must still make a fresh copy
    filter { line -> line.replace("org.apache.pdfbox", "com.tom_roush.pdfbox").replace("org.apache.fontbox", "com.tom_roush.fontbox") }
}
tasks.named("preBuild") { dependsOn(portedEngine) }

// The fonts and the seven OCR languages (about 16 MB, copied into the app's own folder the first time words are read)
val portedResources by tasks.registering(Sync::class) {
    from(rootProject.file("pdf-engine-jvm/src/main/resources")) { include("fonts/**", "tessdata/*.traineddata", "tessdata/LICENSE-tessdata.txt") }
    into(layout.buildDirectory.dir("portedResources"))
}
tasks.named("preBuild") { dependsOn(portedResources) }

/** The Windows engine tests that also run on the phone (round 2: notes, text boxes, pictures, forms, signing, editing text). */
val phoneTests = listOf(
    "NotesTest", "NotesSummaryTest", "TextBoxTest", "TextBoxMoveTest", "TextBoxTurnTest", "TextDraftTest", "TextEditTest",
    "PictureNoteTest", "PictureChangeTest", "PictureTiltTest", "PageImagesTest",
    "FormsTest", "FormBuildTest", "FormDataTest", "FormAndColourTest", "FieldDetectTest", "CertSignTest",
    "DocumentTest", "SnapshotTest", "SearchTest", "LinksTest", "LinkEditTest", "SelectionTest", "ShapeMathTest", "AttachmentsTest", "EraseTest", "MarksTest", "PropertiesTest", "ProtectTest",
    // round 3: page tools and whole-file tools
    "MergeTest", "MergeMixTest", "SplitTest", "SplitSmartTest", "SplitByTextTest", "OrganiseTest", "InsertPagesTest", "BlankPagesTest",
    "CropTest", "OutlineEditTest", "SanitiseTest", "FlattenTest", "BatesTest", "TextExportTest", "PicturesTest", "RedactTest", "CopyLimitToolsTest", "CompressTest",
    "RecoveredDocumentTest", "RepairTest", "WordsToPdfTest",
)
val portedTests by tasks.registering(Sync::class) {
    from(rootProject.file("pdf-engine-jvm/src/test/kotlin")) { include(phoneTests.map { "$it.kt" }) }
    into(layout.buildDirectory.dir("portedTests"))
    inputs.file(project.buildFile) // as above: a stale copy once kept an old "OCR comes later" skip after the filter was gone
    filter { line ->
        line.replace("org.apache.pdfbox", "com.tom_roush.pdfbox").replace("org.apache.fontbox", "com.tom_roush.fontbox")
            .replace("java.io.File(\"../testdata/", "File(\"../testdata/").replace("File(\"../testdata/", "leaf.phonetest.phoneTestFile(\"")
            .replace(Regex("""PDType1Font\((Standard14Fonts\.)?FontName\.([A-Z_]+)\)"""), "PDType1Font.$2")
            .let { if (it.startsWith("import") && it.contains("Standard14Fonts")) "" else it }
            .replace("ProcessHandle.current().pid()", "android.os.Process.myPid()")
            .replace("File(\"src/main/resources/fonts/", "leaf.phonetest.phoneTestFile(\"fonts/")
            // PDFBox 2 on the phone has no class of its own for text boxes: find them by their type
            .replace("filterIsInstance<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationFreeText>()", "filter { it.subtype == \"FreeText\" }")
            // the stand-in fonts are the phone's own (Roboto, Noto Serif), not Windows' (Calibri, Arial)
            .replace("chk.replacementFont!!.startsWith(\"Calibri\")", "chk.replacementFont!!.startsWith(\"Roboto\")")
            .replace("assertEquals(\"Arial\", chk.replacementFont)", "assertEquals(\"Roboto\", chk.replacementFont)")
            // reading words from a picture needs OCR, which comes to the phone in round 3
            // (OCR is on the phone since round 3: the picture-words test runs as it is)
            // the few tests that draw a sample picture use a small phone stand-in for these desktop classes
            .replace("java.awt.image.BufferedImage", "leaf.phonetest.awt.BufferedImage").replace("javax.imageio.ImageIO", "leaf.phonetest.awt.ImageIO")
            .replace("java.awt.Color", "leaf.phonetest.awt.Color")
            // PDFBox 2 on the phone takes no AWT colour or picture: the stand-ins pass red/green/blue and the Bitmap
            .replace(Regex("""(\w+)\.setNonStrokingColor\(Color"""), "leaf.phonetest.awt.fillColour($1, Color")
            .replace("LosslessFactory.createFromImage(d, ", "leaf.phonetest.awt.lossless(d, ")
            // a test that keeps a sample of its output writes it to the app's own cache instead of the build folder
            .replace("File(\"build/", "File(leaf.phonetest.phoneScratch(), \"")
    }
}
tasks.named("preBuild") { dependsOn(portedTests) }

dependencies {
    // PDFBox 2.0 for Android (Apache 2.0): Leaf's editing on the phone
    api("com.tom-roush:pdfbox-android:2.0.27.0")
    // Tesseract for reading words in scans (Apache 2.0), with Leaf's seven bundled languages
    implementation("com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.8.0")
    // Certificate signatures use the BouncyCastle that PdfBox-Android brings (bcprov/bcpkix jdk15to18 1.72, MIT-style licence)
    api(project(":pdf-core"))
    implementation("io.legere:pdfiumandroid:2.0.3")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(kotlin("test"))
}
