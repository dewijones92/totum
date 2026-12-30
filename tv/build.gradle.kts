plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.dewijones92.totum.tv"
    sourceSets {
        getByName("androidTest").assets.directories += listOf(
            "$rootDir/core/playback/src/androidTest/assets",
            layout.buildDirectory.dir("films").get().asFile.path,
        )
    }
    defaultConfig {
        applicationId = "com.dewijones92.totum.tv"
        targetSdk = libs.versions.targetSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0-dev"
    }
    signingConfigs {
        val keystorePath = System.getenv("SIGNING_KEYSTORE_PATH")
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":core:android"))
    implementation(project(":core:cast"))
    implementation(project(":lib:extractors"))
    implementation(project(":lib:media3-ffmpeg"))

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.media3.common)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui.compose)
    implementation(libs.okhttp)

    testImplementation(testFixtures(project(":core:cast")))
    testImplementation(libs.junit)

    androidTestImplementation(composeBom)
    androidTestImplementation(testFixtures(project(":core:cast")))
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

tasks.withType<Test>().configureEach {
    val apks = layout.buildDirectory.dir("outputs/apk").get().asFile.path
    systemProperty("totum.tvApk", "$apks/debug/tv-debug.apk")
    systemProperty("totum.tvReleaseApk", "$apks/release/tv-release.apk")
    systemProperty("totum.tvShots", layout.buildDirectory.dir("tv-shots").get().asFile.path)
    systemProperty("totum.tvFilm", "$rootDir/core/playback/src/androidTest/assets/keyframes-every-5s.mp4")
}
