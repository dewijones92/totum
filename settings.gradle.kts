pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        // Google's copy of Maven Central, asked first; why, and why in this order: ADR 328.
        maven {
            name = "MavenCentralCopy"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            allowInsecureContinueWhenDisabled = true
        }
        // Goes on as well, because the foojay plugin is only on the portal below.
        mavenCentral { allowInsecureContinueWhenDisabled = true }
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        // Google's copy of Maven Central, as above.
        maven {
            name = "MavenCentralCopy"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            allowInsecureContinueWhenDisabled = true
        }
        mavenCentral()
        exclusiveContent {
            forRepository { maven("https://maven.mozilla.org/maven2/") }
            filter { includeGroup("org.mozilla.geckoview") }
        }
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "Totum"
include(":app")
include(":core:android")
include(":core:browser")
include(":core:data")
include(":core:database")
include(":core:domain")
include(":core:karaoke")
include(":core:cast")
include(":core:playback")
include(":core:sound")
include(":core:video")
include(":lib:common")
include(":lib:exsurge")
include(":lib:reminders")
include(":lib:clock")
include(":lib:dailyalarms")
include(":lib:kids")
include(":lib:extractors")
include(":lib:media3-ffmpeg")
include(":lib:stats")
include(":lib:innertube")
include(":lib:sabr")
include(":lib:ytdlp")
include(":lib:ytdlp-chaquopy")
include(":lib:ytdlp-process")
include(":cli")
include(":tv")
if (providers.gradleProperty("totum.browser").isPresent) {
    include(":browser")
}
