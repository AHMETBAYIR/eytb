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
    // Canary artık ham extractor'ı değil, ürünün **gerçek yolunu** test eder:
    // GatedContentSource → NewPipeContentSource → extractor.
    implementation(project(":gate"))
    implementation(project(":data-extractor"))
    // Sürüm numarasını katalogdan okumak için (kaynakta ikinci bir kopya olmasın).
    implementation(libs.newpipe.extractor)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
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

tasks.test {
    useJUnitPlatform()
}
