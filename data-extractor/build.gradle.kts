plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Extractor'a dayanan içerik kaynağı.
//
// Extractor bilinçli olarak `implementation`: bu modülün public API'si yalnızca
// [dev.eytb.data.HttpFetcher] ve [dev.eytb.gate.ContentSource]'dur, dolayısıyla
// `:app` derleme zamanında extractor tiplerini **göremez**. "İkinci yol yok"
// kuralı böylece modül sınırıyla da desteklenir (ADR-0001).
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":gate"))
    implementation(libs.newpipe.extractor)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}
