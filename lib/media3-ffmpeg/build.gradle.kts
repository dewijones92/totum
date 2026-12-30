plugins {
    alias(libs.plugins.android.library)
}

val builtHere = "build/ffmpeg/jniLibs"

android {
    namespace = "com.dewijones92.totum.media3.ffmpeg"
    defaultConfig {
        consumerProguardFiles("proguard-rules.txt")
    }
    sourceSets {
        getByName("main").jniLibs.directories += builtHere
    }
    lint {
        warningsAsErrors = false
        ignoreWarnings = true
    }
}

androidComponents {
    beforeVariants { variant -> variant.deviceTests.values.forEach { it.enable = false } }
}

dependencies {
    compileOnly(libs.checker.qual)
    implementation(libs.androidx.annotation)
    implementation(libs.media3.common)
    api(libs.media3.exoplayer)
}
