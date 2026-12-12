plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// İndirme hattı: Range indirici + DASH ses/video birleştirme (muxing).
//
// Android kütüphanesi çünkü muxing Media3 `Transformer`'a dayanıyor. Kararlar
// `docs/research/ticket-09-10-downloads.md`: Media3 `DownloadManager` KULLANILMIYOR
// (mux zorunlu olduğu için URL'ye bağlı geçici alan yığınına dönüşüyor), muxing
// `Transformer` + `setTransmuxAudio/Video(true)` ile yapılıyor — o bayraklar
// olmadan 1.11.1 her parçayı yeniden kodluyor.
android {
    namespace = "dev.eytb.download"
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
    api(project(":gate"))
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.datasource)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(kotlin("test"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
