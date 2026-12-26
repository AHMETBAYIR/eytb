plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Çökme raporu modeli + redaktör + yerel yazıcı (ticket 73 · 74).
//
// **Saf JVM ve bağımlılıksız — bu modülün hiçbir `project(...)` bağımlılığı yoktur.**
// Sızıntı bir inceleme sorusu değil, bir **derleme hatası** olsun diye: `ChannelId`,
// `VideoId`, `AllowList`, `WatchEntry`, `:gate`/`:lists`/`:data-index` tipleri bu modülün
// classpath'inde **yok**, dolayısıyla rapora tip düzeyinde giremezler (spec §8).
// `:app` buraya bağımlıdır, tersi değil.
//
// Ters yönü `ModuleIsolationTest` (bu modülün test kaynak seti) denetler: `:policy`,
// `:lists`, `:data-index`, `:gate` build dosyalarında `:crash` geçemez ve buradan hiçbir
// projeye bağımlılık verilemez.
//
// Android tipleri (`Build`, `Context`, `ApplicationExitInfo`) burada **yok**: cihaz
// bilgisi `CrashEnvironment` olarak `:app`'ten düz değerlerle gelir, dosya yolu ise
// `java.io.File` (Android'de de aynı tip). Bu yüzden redaksiyon ve disk kuralları
// emülatörsüz test edilir.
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
