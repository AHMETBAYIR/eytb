plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// Yerel arama indeksinin Android/Room implementasyonu.
//
// Arayüz ve kurallar `:data-index` içinde (saf Kotlin, Android'siz test edilir);
// burada yalnızca depolama ve arka plan doldurma yaşar. Böylece indeksin *kuralları*
// ile *depolama biçimi* ayrı kalıyor.
//
// FTS kararı (cihazda ölçüldü, docs/research/ticket-06-local-index.md):
// **FTS4 + unicode61 + katlanmış gölge sütun**. FTS5 bu cihazda yok
// ("no such module: fts5", Android 16 / API 36).
android {
    namespace = "dev.eytb.index.room"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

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
    api(project(":data-index"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(kotlin("test"))
}
