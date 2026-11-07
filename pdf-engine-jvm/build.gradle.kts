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
}
tasks.test { useJUnitPlatform(); jvmArgs("-Xmx1g") }
