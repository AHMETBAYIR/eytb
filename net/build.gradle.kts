plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Ağ katmanı: Cronet (Chromium yığını) arkasında.
//
// Neden ayrı modül: Cronet native `.so` getiriyor ve asenkron bir API'si var. Onu
// `:app`'e doğrudan koymak, ağ seçimini ürün koduna gömerdi; burada tutunca hem
// `HttpFetcher` (extractor) hem Media3 `DataSource` (oynatma/indirme) aynı motordan
// besleniyor ve ileride OkHttp'ye dönmek tek dosyalık bir iş oluyor.
//
// Bedeli ölçülmüş: `cronet-embedded:143.7445.0` AAR'ı 13.1 MB; `abiFilters` ile
// arm64+armv7'ye indirildiğinde APK'ya kabaca 6-8 MB ekliyor.
android {
    namespace = "dev.eytb.net"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        minSdk = 26
        // x86 yok: dağıtım yalnızca ARM. Native ABI'leri ikiye indirir.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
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
    api(libs.org.chromium.cronet.api)
    implementation(libs.org.chromium.cronet.embedded)

    // Media3'ün Cronet data source'u `play-services-cronet`'e bağlı: GMS'teki sürümü
    // varsayıyor, yani `CronetEngine` bir GMS sağlayıcısından gelmeyi bekliyor. Biz
    // implementasyonu kendimiz paketliyoruz (`cronet-embedded`), dolayısıyla GMS
    // dışlanıyor: cihazda Play Services olmasa da motor yerel sağlayıcıdan kurulur.
    implementation(libs.androidx.media3.datasource.cronet) {
        exclude(group = "com.google.android.gms")
    }
    implementation(libs.androidx.media3.datasource)
    // `HttpFetcher` arayüzü burada yaşıyor.
    implementation(project(":data-extractor"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(kotlin("test"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
