import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.dewijones92.totum.browser.app"
    defaultConfig {
        applicationId = "com.dewijones92.totum.browser"
        targetSdk = libs.versions.targetSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0-dev"
        buildConfigField("String", "UBLOCK", "\"${libs.versions.ublockOrigin.get()}\"")
        buildConfigField("String", "ENGINE", "\"${libs.versions.geckoview.get()}\"")
    }
    flavorDimensions += "chip"
    productFlavors {
        create("x64") { dimension = "chip" }
        create("arm64") { dimension = "chip" }
        create("arm32") { dimension = "chip" }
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    sourceSets {
        getByName("main").assets.directories += layout.buildDirectory.dir("ublock").get().asFile.path
    }
    androidResources {
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~"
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

configurations.configureEach {
    exclude(group = "com.google.android.gms")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":core:android"))
    implementation(project(":core:browser"))
    "x64Implementation"(libs.geckoview.x64)
    "arm64Implementation"(libs.geckoview.arm64)
    "arm32Implementation"(libs.geckoview.arm32)

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)

    androidTestImplementation(composeBom)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.okhttp.mockwebserver)
}

val enginePins = layout.projectDirectory.file("engine.sha256").asFile
val ublockBridge = layout.buildDirectory.file("ublock/ubo/js/totum-bridge.js").get().asFile

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val engine = variant.runtimeConfiguration.incoming.artifactView {
        attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "aar")
        componentFilter { it is ModuleComponentIdentifier && it.group == "org.mozilla.geckoview" }
    }.files
    val check = tasks.register("checkThePartsOf$name") {
        inputs.files(engine, enginePins)
        doLast {
            if (!ublockBridge.isFile) throw GradleException("Run python3 tools/browser/get-ublock.py first")
            val pinned = enginePins.readLines().associate { it.substringAfter("  ") to it.substringBefore("  ") }
            val found = engine.files.associate { file ->
                val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                file.name to digest.joinToString("") { "%02x".format(it) }
            }
            if (found.size != 1 || found.any { (file, hash) -> pinned[file] != hash }) {
                throw GradleException("The engine is not the one pinned in browser/engine.sha256: $found")
            }
        }
    }
    tasks.matching { it.name == "pre${name}Build" }.configureEach { dependsOn(check) }
}
