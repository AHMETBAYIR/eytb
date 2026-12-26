plugins {
    alias(libs.plugins.android.library)
}

// Oynatma katmanı: servis, oturum, kaynak kurucu, hata eşleyici, devam konumu.
//
// Modül sınırı bilinçli (docs/research/ticket-07-playback.md, "eytb için öneri"):
// ExoPlayer, MediaSource ve extractor tipleri yalnızca burada yaşar; :app yalnızca
// Compose ekranlarını ve bir MediaController'ı tutar. Böylece "ikinci yol yok"
// kuralı (ADR-0001) derleyiciyle de desteklenir: :app, ExoPlayer'a adıyla bile
// dokunamaz.
//
// Media3 artifact listesi kapalıdır: media3-cast (proprietary Google Cast SDK) ve
// media3-decoder-ffmpeg (non-free) asla eklenmez — F-Droid ikisini de reddeder.
// media3-datasource burada **ayrıca** ilan edilmez; media3-exoplayer onu `compile`
// kapsamında getiriyor (POM doğrulandı), yani ayrı bir artifact değil, onaylı
// grafiğin parçası. media3-transformer şimdilik gerekmiyor: muxing bir *indirme*
// işi, oynatma iki ayrı kaynağı merge ederek yapılıyor.
android {
    namespace = "dev.eytb.playback"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    // AGP 9 minimum/default Build Tools 36.0.0.
    buildToolsVersion = "36.0.0"

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // :gate (ve onun `api`'si olan :policy) — kapı kararı ve DTO'lar.
    api(project(":gate"))
    // SABR akış okuyucusu (`SabrStreamReader`/`SabrClient`) ve `HttpFetcher` arayüzü.
    // `implementation`: `:app` bu tipleri görmez, yalnız `:playback` kullanır (ADR-0001).
    implementation(project(":data-extractor"))

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    // Canlı yayın (ticket 37): extractor canlı için HLS manifesti veriyor; DASH üreticileri
    // çalışan yayında `sq=0` bulamıyor (ölçüm: `:data-extractor/StreamRouting`). HLS modülü
    // Apache-2.0 ve media3'ün parçası — kapalı kaynak Cast SDK'sıyla ilgisi yok.
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.session)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlin.test.junit5)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}
