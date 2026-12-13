pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipeExtractor is JitPack-only (upstream). Its own transitive
        // dependencies (nanojson, timeago-parser) are published there too.
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.TeamNewPipe")
            }
        }
    }
}

rootProject.name = "eytb"

include(":app")
include(":playback")
include(":policy")
include(":gate")
include(":data-extractor")
include(":data-index")
include(":auth")
include(":download")
include(":index-room")
include(":net")
include(":canary")

// Yerel oynatma listeleri (ticket 21): veri modeli + saf kurallar, Android'siz.
include(":lists")
