plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("dev.eytb.canary.MainKt")
}

dependencies {
    // Declared here, pinned once in gradle/libs.versions.toml.
    implementation(libs.newpipe.extractor)
}

// The extractor version is taken from the catalog at build time and baked into a
// resource, so no second copy of the version string exists in source.
val extractorVersion: String = libs.versions.newpipeExtractor.get()

tasks.processResources {
    val version = extractorVersion
    inputs.property("eytb.extractor.version", version)
    filesMatching("eytb/canary.properties") {
        expand("extractorVersion" to version)
    }
}
