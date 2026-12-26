plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Yerel arama indeksi: saf Kotlin arayüz. Room implementasyonu `:app` içinde yaşayacak,
// böylece Room tipleri modül sınırını geçmez ve indeksin kuralları Android'siz test edilir.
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

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlin.test.junit5)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}
