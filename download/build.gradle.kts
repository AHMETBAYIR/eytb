plugins {
    alias(libs.plugins.android.library)
}

// İndirme hattı: Range indirici (progressive) + parça indirici (DVR), iz başına dosya.
//
// ADR-0010 mux'u kaldırdı: modül artık Media3'e **hiç** bağlı değil (eski
// `TransformerTrackMuxer` silindi). Kararlar `docs/research/ticket-09-10-downloads.md`.
// Android kütüphanesi olması yalnız `Context`'e bakan dosya yolu yardımcıları yüzünden
// (`AndroidDownloads`); hattın kendisi Android'siz, JVM testinde çalışıyor.
android {
    namespace = "dev.eytb.download"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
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

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
