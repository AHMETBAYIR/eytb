plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.eytb"
    compileSdk = 36
    // Only 35.0.0 is installed on the reference machine; do not let AGP default
    // to a build-tools version that is not there.
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "dev.eytb"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        // eytb hedefi kol/el cihazı. x86/x86_64 hiçbir zaman dağıtılmayacak, dolayısıyla
        // APK'ya girmemeli: androidx.graphics.path gibi bağımlılıklar aksi halde dört
        // mimariyi birden paketliyor. Emülatörde çalıştırmak bir gereksinim değil.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildFeatures {
        compose = true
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

    // Oynatma: :app yalnızca MediaController'ı ve PlayerView'ı görür. ExoPlayer,
    // MediaSource ve extractor tipleri :playback içinde kalır (ticket-07 modül sınırı).
    implementation(project(":playback"))
    // media3-session: MediaController. media3-ui: PlayerView. İkisi de izinli listede;
    // media3-cast ve media3-decoder-ffmpeg asla (F-Droid ret).
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    debugImplementation(libs.androidx.compose.ui.tooling)
}
