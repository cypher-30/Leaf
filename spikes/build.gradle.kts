plugins {
    kotlin("jvm") version "2.2.10"
    application
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("net.sourceforge.tess4j:tess4j:5.20.0")
    // downloaded once by hand (Gradle's download kept resetting); Kotlin stdlib is already on the classpath
    implementation(files("libs/pdfium-jvm-157.0.8100.0.jar"))
}
application { mainClass.set(providers.gradleProperty("spike").orElse("GenPdfsKt")) }
tasks.withType<JavaExec> { jvmArgs("-Xmx2g", "-Dfile.encoding=UTF-8"); workingDir = rootDir }
