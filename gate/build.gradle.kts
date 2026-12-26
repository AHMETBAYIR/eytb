plugins {
    alias(libs.plugins.kotlin.jvm)
}

// İçerik kapısı: tek arayüz + üstünde fail-closed decorator (ADR-0001).
//
// Bu modül bilinçli olarak Android'siz ve extractor'sız: kapının kuralı, extractor'ın
// ağ davranışından bağımsız olarak JVM testinde kanıtlanabilsin. Extractor'a dayanan
// implementasyon :data-extractor'da yaşar ve extractor'ı `implementation` ile tutar,
// böylece :app onu derleme zamanında göremez.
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
    api(project(":policy"))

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
