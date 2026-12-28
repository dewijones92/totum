plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.dewijones92.totum.extractors"
}

androidComponents {
    beforeVariants { variant -> variant.deviceTests.values.forEach { it.enable = false } }
    onVariants { variant ->
        variant.hostTests.values.forEach { it.sources.kotlin?.addStaticSourceDirectory("src/sharedTest/kotlin") }
    }
}

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    implementation(project(":lib:common"))
    api(libs.media3.exoplayer)

    testImplementation(libs.junit)
}
