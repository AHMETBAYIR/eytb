plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing lives outside the repository (signing.gradle.kts at the root):
// it reads the keystore path and the passwords from the environment and, when
// they are absent, leaves the release build unsigned and says so in one line.
apply(from = rootProject.file("signing.gradle.kts"))

android {
    namespace = "dev.eytb"
    // Compose BOM 2026.12 / lifecycle 2.11 / activity 1.13 compileSdk 37.1+ ister;
    // referans makinede android-37.2 kurulu (minor API 2). AGP 9 blok DSL'i.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    // AGP 9 minimum/default Build Tools 36.0.0; reference machine has 36.0.0.
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "dev.eytb"
        minSdk = 26
        targetSdk = 36
        versionCode = 46
        versionName = "0.12.25"
        // eytb hedefi kol/el cihazı. x86/x86_64 hiçbir zaman dağıtılmayacak, dolayısıyla
        // APK'ya girmemeli: androidx.graphics.path gibi bağımlılıklar aksi halde dört
        // mimariyi birden paketliyor. Emülatörde çalıştırmak bir gereksinim değil.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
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

// **Anonim kullanım sayacı uç noktası** (ADR-0041, AGP 9 BuildConfig recipe):
// `defaultConfig.buildConfigField` yerine yeni DSL'in `androidComponents.onVariants`
// + `variant.buildConfigFields` public API'si. Değer yayın derlemesinde
// `-PeytbUsagePingUrl=https://.../ping` ile gömülür; boşsa ağa çıkılmaz.
androidComponents {
    onVariants { variant ->
        variant.buildConfigFields?.put(
            "USAGE_PING_URL",
            com.android.build.api.variant.BuildConfigField(
                type = "String",
                value = "\"${providers.gradleProperty("eytbUsagePingUrl").orElse("").get().replace("\\", "\\\\").replace("\"", "\\\"")}\"",
                comment = "Anonim kullanım sayacı uç noktası (ADR-0041)",
            ),
        )
    }
}

// Release signing, second half of signing.gradle.kts: that script reads the
// keystore path and the passwords from the environment and puts them in the
// `eytbReleaseSigning` extra property — or logs one line and leaves it unset,
// in which case the release build stays unsigned. AGP types are only usable
// here, not in the script plugin, hence the split.
(extra.properties["eytbReleaseSigning"] as Map<*, *>?)?.let { signing ->
    android {
        val releaseSigning = signingConfigs.create("release") {
            storeFile = signing["storeFile"] as File
            storeType = "jks"
            storePassword = signing["storePassword"] as String
            keyAlias = signing["keyAlias"] as String
            keyPassword = signing["keyPassword"] as String
            // v2 + v3 only. minSdk 26 means no device that can install this APK
            // needs the v1 JAR signature, and leaving it out keeps the file smaller.
            // AGP zipaligns before signing — never zipalign afterwards, it strips the
            // signing block (docs/release-runbook.md §2.6). Measured on the signed
            // APK: v2 true, v3 true, v1 false.
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
        buildTypes {
            getByName("release") {
                signingConfig = releaseSigning
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // Kapı + politika + extractor adaptörü. `:data-extractor` extractor'ı `implementation`
    // ile tuttuğu için extractor tipleri buraya **derleme zamanında** sızmaz.
    implementation(project(":gate"))
    implementation(project(":data-extractor"))
    // WebPO/BotGuard challenge & integrity-token JSON ayrıştırması (same artifact
    // already used by :data-extractor; pure-JVM so JVM tests work).
    implementation(libs.nanojson)

    // Yerel oynatma listeleri (ticket 21): saf veri modeli + kurallar. SQLite uyarlaması
    // burada (`SqlitePlaylistStore`); `:lists` Android görmez, bu yüzden JVM testli.
    implementation(project(":lists"))

    // PIN doğrulama, deneme merdiveni ve yeniden kilitlenme kuralları (ADR-0004).
    // `:auth` Android'siz saf Kotlin; buradaki tek işi SharedPreferences adaptörü.
    implementation(project(":auth"))

    // Çökme raporu (ticket 73 · 74): kapalı alan listesi, redaktör ve dosya yazıcısı.
    // Bağımlılık yönü tek: `:app` → `:crash`. Modül Android görmez, bu yüzden redaksiyon
    // ve disk kuralları emülatörsüz test edilir; buradaki tek iş `Build.*` künyesini
    // toplamak (`CrashRecorder`) ve handler'ı kurmak.
    implementation(project(":crash"))

    // **Yerel arama indeksi** (ticket 06 · 26, ADR-0003): Room/FTS4 deposu ve arama sorgusu.
    // Kotlin tarafındaki arayüz `:data-index`'te (Android'siz test edilir), Room uyarlaması
    // burada. `:index-room` ağ modüllerine bağlı **değil**, yani arama yolu ağa çıkamaz.
    implementation(project(":index-room"))

    // **`FileProvider`** (ticket 76) — tanılama dosyasını `ACTION_SEND` ile paylaşmak için.
    // **Yeni bağımlılık yok**: `androidx.core` zaten `activity-compose` üzerinden grafikte ve
    // `api` kapsamıyla görünür (`activity` → `core-ktx` → `core`), `gradle/verification-metadata.xml`
    // de onu zaten doğruluyor. Buraya açık bir satır yazmak grafiği yeniden çözdürüyor ve
    // doğrulamayı düşürüyor (ölçüldü: `lifecycle-runtime-2.6.2.module` doğrulanamadı), o yüzden
    // bağımlılık **eklenmiyor**. Ağ izni, servis, WorkManager yok.

    // `ProcessLifecycleOwner` — **ebeveyn modu**'nun arka plandan dönüşte kilitlenmesi
    // (ticket-04 §4). Etkinliklerin bileşimi sayıldığı için arka plan oynatma servisi
    // ebeveyn modunu açık tutamaz. Katalogda alias yok (libs.versions.toml bu ticket'ın
    // sahipliği dışında); aynı sürüm hattı lifecycle-runtime ile geliyor.
    implementation(libs.androidx.lifecycle.process)

    // Oynatma: :app yalnızca MediaController'ı ve PlayerView'ı görür. ExoPlayer,
    // MediaSource ve extractor tipleri :playback içinde kalır (ticket-07 modül sınırı).
    implementation(project(":playback"))
    // media3-session: MediaController. media3-ui: PlayerView. `media3-exoplayer` yalnızca
    // **debug** variantında: indirme kanıt ekranı (app/src/debug) yerel dosyayı kendi
    // oynatıcısıyla açıyor. Release'te ExoPlayer'a doğrudan dokunulmaz (ticket-07 modül sınırı).
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    // İndirme hattı: ticket 31 ile **ürün yüzeyi** oldu (uzun basma menüsü → "İndir" → popup).
    // `implementation`, çünkü `AppContainer.downloadStatus/downloadPlan/startDownload`
    // `DownloadSpec`, `DownloadRuntime` ve `DownloadService` tiplerini kullanıyor; `debugImplementation`
    // kalsaydı release varyantı derlenmezdi. Yan etki doğru yönde: `:download`un kendi manifesti
    // (`FOREGROUND_SERVICE_DATA_SYNC`, `dataSync` servisi) release'e de birleşiyor — popup'ın
    // çalışması için gereken tam olarak bu.
    implementation(project(":download"))
    // media3-exoplayer yalnızca **debug** variantında kalıyor: indirme kanıt ekranı
    // (app/src/debug `ProbeActivity`) yerel dosyayı kendi oynatıcısıyla açıyor. Release'te
    // ExoPlayer'a doğrudan dokunulmaz (ticket-07 modül sınırı).
    debugImplementation(libs.androidx.media3.exoplayer)

    debugImplementation(libs.androidx.compose.ui.tooling)

    // `:app`'in kendi JVM testi: ret cümleleri (`DenyTextsTest`). Ekranın kendisi seam
    // değil (spec §"Test kararları"), ama `DenyReason` → cümle eşlemesi saf bir fonksiyon:
    // "her gerekçe tek cümle" ve "ret ağ hatası gibi görünmez" iddiaları emülatörsüz
    // doğrulanır. Aynı JUnit 5 düzeni `:index-room` ile aynı.
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlin.test.junit5)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
