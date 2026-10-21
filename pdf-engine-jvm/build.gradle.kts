plugins { kotlin("jvm") }
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":pdf-core"))
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("net.sourceforge.tess4j:tess4j:5.20.0")
    implementation(files("../libs/pdfium-jvm-157.0.8100.0.jar"))
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform(); jvmArgs("-Xmx1g") }
