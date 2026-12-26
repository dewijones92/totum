plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.dewijones92.totum.shared"
    buildFeatures {
        compose = true
    }
}

// It has no device tests. CI counts the test apps on the emulator (tools/ci/instrumented-tests.py), so an empty one
// would be one too many.
androidComponents {
    beforeVariants { variant -> variant.deviceTests.values.forEach { it.enable = false } }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core:domain"))
    implementation(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
}
