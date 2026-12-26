plugins {
    alias(libs.plugins.kotlin.jvm)
}

// PIN doğrulama ve ebeveyn modu kuralları — saf Kotlin, Android'siz.
//
// `javax.crypto` hem JVM'de hem Android'de var, dolayısıyla bu mantık emülatörsüz test
// edilebiliyor. Kalıcılık (`SharedPreferences`) ve yaşam döngüsü (`ProcessLifecycleOwner`)
// `:app` tarafında kalır; bu modül yalnızca kuralları taşır (ADR-0004).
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
