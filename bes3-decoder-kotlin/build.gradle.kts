plugins {
    kotlin("jvm") version "2.4.10"
    application
}

group = "de.bes3analyzer"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("de.bes3analyzer.decoder.CliKt")
}

tasks.test {
    useJUnitPlatform()
}
