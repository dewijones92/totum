plugins {
    alias(libs.plugins.kotlin.jvm)
    // The backup file is @Serializable; parsing elsewhere in this module only reads JSON.
    alias(libs.plugins.kotlin.serialization)
    `java-test-fixtures`
}

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    api(project(":core:domain"))
    api(project(":core:sound"))
    api(project(":lib:stats"))
    api(project(":lib:ytdlp"))
    api(project(":lib:innertube"))
    api(project(":core:cast"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testFixturesImplementation(testFixtures(project(":lib:common")))
    testFixturesImplementation(libs.kotlinx.serialization.json)
    // Only compiled against: the emulator tests use these fixtures too, and need no web server in their APK.
    testFixturesCompileOnly(libs.okhttp)
    testFixturesCompileOnly(libs.okhttp.mockwebserver)
    testFixturesCompileOnly(libs.okhttp.tls)
    testImplementation(testFixtures(project(":lib:common")))
  // The home-server client is HTTP-shaped; its credential handling is only meaningfully
  // testable by inspecting the headers that actually go out.
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.okhttp.tls)
    testImplementation(libs.kotlinx.coroutines.test)
}
