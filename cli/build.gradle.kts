// The desktop front end. Same libraries as the app, no Android anywhere near it.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.dewijones92.totum.cli.MainKt")
    applicationName = "totum"
}

dependencies {
    implementation(project(":lib:common"))
    implementation(project(":lib:ytdlp"))
    implementation(project(":lib:ytdlp-process"))
    implementation(project(":core:data"))
    implementation(project(":core:karaoke"))
    implementation(project(":core:video"))
    implementation(project(":core:sound"))
    implementation(project(":core:cast"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    // The engine fake that ships with the library, so the CLI's tests need no engine of their own.
    testImplementation(project(":lib:ytdlp"))
    testImplementation(testFixtures(project(":lib:common")))
    testImplementation(testFixtures(project(":core:data")))
    testImplementation(testFixtures(project(":core:cast")))
}

// The version travels in the jar manifest, so `totum version` reports the same number the
// release does without a generated source file to keep in step.
tasks.named<Jar>("jar") {
    manifest { attributes("Implementation-Version" to (project.findProperty("versionName") ?: "dev")) }
}

// A single archive to publish beside the APK. `installDist` gives the same tree locally.
tasks.named<Zip>("distZip") { archiveFileName.set("totum-cli.zip") }
tasks.named<Tar>("distTar") { archiveFileName.set("totum-cli.tar") }

tasks.named<Test>("test") {
    inputs.file(rootProject.file("server/totum-cli/jq-sandbox.sh")).withPropertyName("jqSandboxScript")
    inputs.file(rootProject.file("tools/pi/deploy-when-idle.sh")).withPropertyName("deployWhenIdleScript")
    inputs.files(rootProject.fileTree("server") { include("*/docker-compose.yml") })
        .withPropertyName("serviceComposeFiles")
    inputs.file(rootProject.file("app/src/main/res/values/strings.xml")).withPropertyName("appStrings")
    inputs.dir(rootProject.file("tools/handoff/hermes-audio/fixtures")).withPropertyName("hermesAudioFixtures")}
