plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.dewijones92.totum.kids"
    buildFeatures {
        compose = true
    }
}

androidComponents {
    beforeVariants { variant -> variant.deviceTests.values.forEach { it.enable = false } }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":lib:kids"))
    implementation(project(":core:android"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
