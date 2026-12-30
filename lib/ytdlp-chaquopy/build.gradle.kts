plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.chaquopy)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.dewijones92.totum.ytdlp.chaquopy"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        // Travels with the module: Python calls ProgressListener.onProgress by name.
        consumerProguardFiles("consumer-rules.pro")

        buildConfigField("String", "BUNDLED_YT_DLP", "\"${libs.versions.ytdlp.get()}\"")
        buildConfigField("String", "BUNDLED_YT_DLP_EJS", "\"${libs.versions.ytdlpEjs.get()}\"")

        ndk {
            // x86_64 is for the emulators. The release for phones is built with -PphoneOnly, without that Python.
            //noinspection ChromeOsAbiSupport
            abiFilters += "arm64-v8a"
            if (!project.hasProperty("phoneOnly")) abiFilters += "x86_64"
        }
    }
}

chaquopy {
    defaultConfig {
        // Must match the build machine's python3 minor version (Chaquopy requirement).
        version = "3.12"
        pip {
            install("yt-dlp==${libs.versions.ytdlp.get()}")
            // The JS challenge solver scripts. yt-dlp finds a runtime through these — without
            // the package it reports "JS Challenge Providers: ... (unavailable)" and silently
            // returns a single 360p format for videos YouTube serves at 1080p. Shipping
            // QuickJS alone achieved nothing until this was added. Pinned beside yt-dlp: each
            // yt-dlp release accepts exactly one solver version (totum_solver_pair_test.py).
            install("yt-dlp-ejs==${libs.versions.ytdlpEjs.get()}")
            install("requests")
        }
    }
}

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    api(project(":lib:ytdlp"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.javascriptengine)

    testImplementation(libs.junit)
    testImplementation(testFixtures(project(":lib:ytdlp")))

    androidTestImplementation(libs.junit)
    androidTestImplementation(testFixtures(project(":lib:ytdlp")))
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
