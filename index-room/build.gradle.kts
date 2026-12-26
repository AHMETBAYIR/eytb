plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

// Yerel arama indeksinin Android/Room implementasyonu.
//
// Arayüz ve kurallar `:data-index` içinde (saf Kotlin, Android'siz test edilir);
// burada yalnızca depolama ve arka plan doldurma yaşar. Böylece indeksin *kuralları*
// ile *depolama biçimi* ayrı kalıyor.
//
// FTS kararı (cihazda ölçüldü, docs/research/ticket-06-local-index.md):
// **FTS4 + unicode61 + katlanmış gölge sütun**. FTS5 bu cihazda yok
// ("no such module: fts5", Android 16 / API 36, SQLite 3.50.6).
//
// Backfill kuralları (`dev.eytb.index.backfill`) bilinçli olarak Room'a değmiyor:
// `:index-room:test` içinde JVM'de, emülatörsüz koşuyorlar.
android {
    namespace = "dev.eytb.index.room"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

ksp {
    // Şema dışa aktarımı: cihaz doğrulaması ve ileride migration'lar bu JSON'daki
    // DDL'den okunur. Dizin commit'lenir (rapor §8, "Room notları").
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    api(project(":data-index"))

    // `api`, `implementation` değil: `EytbIndexDatabase` **açık** bir tip ve `RoomDatabase`'ten
    // türüyor. `implementation` ile tutulduğunda `:app` bu üst tipi göremiyor ve
    // "Cannot access 'RoomDatabase' which is a supertype" hatası veriyor (ölçüldü).
    api(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlin.test.junit5)

    // Cihaz testi: Room'un ürettiği FTS4 şeması gerçek Android SQLite'ında çalışıyor mu.
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
