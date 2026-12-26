plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Yerel oynatma listeleri: veri modeli + saf kurallar (ticket 21).
//
// Bu modül bilinçli olarak Android'siz: "aynı video iki kez eklenmez", sıra/pozisyon
// kuralları, allowlist görünürlüğü ve kuyruk planı emülatörsüz JVM testinde kanıtlanabilsin.
// SQLite uyarlaması `:app`'te (`SqlitePlaylistStore`), tıpkı `:data-index`/`:index-room`
// ayrımındaki gibi.
//
// Bağımlılık yönü tek: `:policy` (ChannelId, VideoId, ProfileId, AllowList). `:gate`'e
// bağlanmıyor — liste bir içerik kaynağı değil, yalnız kimlik ve künye taşıyor.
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
