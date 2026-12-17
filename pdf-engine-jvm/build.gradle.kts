plugins { kotlin("jvm") }
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":pdf-core"))
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("net.sourceforge.tess4j:tess4j:5.20.0")
    // Certificate signatures (F034/F035). MIT-style licence; already on the runtime classpath through Tess4J, now named directly.
    implementation("org.bouncycastle:bcpkix-jdk18on:1.84")
    implementation("org.bouncycastle:bcprov-jdk18on:1.84")
    implementation(files("../libs/pdfium-jvm-157.0.8100.0.jar"))
    testImplementation(kotlin("test"))
    // veraPDF (GPL-3.0+ or MPL-2.0): checks PDF/UA and PDF/A output in tests only; never shipped with Leaf
    testImplementation("org.verapdf:validation-model-jakarta:1.30.2")
}
tasks.test {
    useJUnitPlatform(); jvmArgs("-Xmx1g")
    // -PleafAppendFrom=0 makes every adding edit an appended (incremental) version, to prove PDFBox records each kind of change
    providers.gradleProperty("leafAppendFrom").orNull?.let { systemProperty("leaf.appendFrom", it) }
}
