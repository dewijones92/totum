// Top-level build file where you can add configuration options common to all sub-projects/modules.
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.Lint
import io.gitlab.arturbosch.detekt.extensions.DetektExtension

plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.compose.compiler) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.detekt) apply false
  alias(libs.plugins.kover) apply false
}

val detektFormatting = libs.detekt.formatting

// Ratchet upwards as coverage grows; never downwards without a recorded reason.
val MIN_LOGIC_MODULE_COVERAGE_PERCENT = 75

// One lint policy for every Android module, current and future.
val lintPolicy: Lint.() -> Unit = {
  warningsAsErrors = true
  abortOnError = true
  // Version-freshness nags break CI on every upstream release, not on code changes.
  // Dependency updates are handled deliberately, not by lint.
  disable += listOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
}

// One set of Android build defaults; modules declare only what is theirs
// (namespace, dependencies, features).
val (projectCompileSdk, projectCompileSdkMinor) = libs.versions.compileSdk.get().split(".").map(String::toInt)
val projectMinSdk = libs.versions.minSdk.get().toInt()
val tvMinSdk = libs.versions.tvMinSdk.get().toInt()
val browserMinSdk = libs.versions.browserMinSdk.get().toInt()
val modulesOnTheTv = setOf(":tv", ":core:android", ":lib:extractors", ":lib:media3-ffmpeg")

val androidDefaults: com.android.build.api.dsl.CommonExtension.(Int) -> Unit = { lowestSdk ->
  compileSdk = projectCompileSdk
  compileSdkMinor = projectCompileSdkMinor
  defaultConfig.minSdk = lowestSdk
  compileOptions.sourceCompatibility = JavaVersion.VERSION_17
  compileOptions.targetCompatibility = JavaVersion.VERSION_17
  lint.lintPolicy()
}

/**
 * Live tests — the ones that talk to real YouTube — are excluded from the ordinary `test` task and
 * run only when `totum.liveTests` is set.
 *
 * They belong in a separate phase for one reason and it is not speed: a GitHub runner is a
 * datacentre IP that YouTube bot-checks, so running them there would fail for the environment rather
 * than for the code. CI runs them through Dewi's home connection instead
 * (`tools/ci/live-test-via-home.sh`), where a failure means what it says.
 *
 * Marked by PACKAGE (`…video.live`) rather than by a name convention, so a new one cannot join the
 * default task by being called something slightly different.
 */
val liveTestsRequested = providers.gradleProperty("totum.liveTests").isPresent

val exsurgeTestsRequested = providers.gradleProperty("totum.exsurgeTests").isPresent

val optInTestPhases = mapOf(
  "com.dewijones92.totum.*.live.*" to liveTestsRequested,
  "com.dewijones92.totum.*.audioquality.*" to providers.gradleProperty("totum.audioQualityTests").isPresent,
  "com.dewijones92.totum.exsurge.*" to exsurgeTestsRequested,
  "com.dewijones92.totum.tv.emulator.*" to providers.gradleProperty("totum.tvOnAnEmulator").isPresent,
)

// Every module gets the same static-analysis gate; adding a module adds its gate.
subprojects {
  apply(plugin = "io.gitlab.arturbosch.detekt")

  extensions.configure<DetektExtension> {
    buildUponDefaultConfig = true
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    source.setFrom(
      "src/main/java",
      "src/main/kotlin",
      "src/test/java",
      "src/test/kotlin",
      "src/androidTest/java",
      "src/androidTest/kotlin",
      "src/sharedTest/java",
    )
    parallel = true
    autoCorrect = true
  }

  dependencies {
    add("detektPlugins", detektFormatting)
  }

  // Applied to every module's JVM test tasks, so a live test added anywhere is excluded by the
  // same rule rather than by remembering to configure its module.
  tasks.withType<Test>().configureEach {
    filter {
      val requested = optInTestPhases.filterValues { it }.keys
      if (requested.isNotEmpty()) {
        requested.forEach(::includeTestsMatching)
      } else {
        optInTestPhases.keys.forEach(::excludeTestsMatching)
      }
      // BOTH branches. Most modules hold no live tests at all, so in the live phase their filter
      // matches nothing — and Gradle treats that as a failure. It killed `:core:domain:test` in CI
      // before `:app`'s live tests ran at all, so the one test the phase exists for never executed
      // and the red build blamed something else entirely.
      isFailOnNoMatchingTests = false
    }
    // Forwarded EXPLICITLY, because `-Dname=value` on the command line sets the property on Gradle's
    // own JVM and the fork that runs the tests never sees it -- so an investigation input looks like
    // it was ignored. An allowlist rather than a blanket copy: a test should be able to say which
    // inputs it takes.
    listOf("poToken", "poTokenBinding", "visitorData", "playerPoToken", "poTokenInUrl", "clientInfo", "sabrEndpoint", "ustreamerConfig", "sabrAudio", "sabrEndpoint2", "ustreamerConfig2", "describeBuffer", "paced", "playbackPosition", "readaheadMs", "sentinelRange", "stickyResolution", "tracks", "java.net.preferIPv4Stack", "sabrUserAgent", "startAtMs").forEach { name ->
      providers.systemProperty(name).orNull?.let { systemProperty(name, it) }
    }
  }

  val lowestSdk = when (path) {
    in modulesOnTheTv -> tvMinSdk
    ":browser" -> browserMinSdk
    else -> projectMinSdk
  }
  plugins.withId("com.android.application") {
    extensions.configure<ApplicationExtension> { androidDefaults(lowestSdk) }
  }
  plugins.withId("com.android.library") {
    extensions.configure<LibraryExtension> { androidDefaults(lowestSdk) }
  }

  // Coverage gate on logic modules; :app is report-only (Compose UI distorts numbers).
  // Adapter modules are exempt: they are thin bridges to on-device machinery (Room,
  // embedded Python, Media3) verified by instrumented tests, whose coverage the JVM
  // gate cannot see.
  // :lib:media3-ffmpeg is Media3's own code, unchanged (ADR 324).
  val koverExemptAdapters =
    setOf(
      ":core:android",
      ":core:database",
      ":core:playback",
      ":lib:extractors",
      ":lib:media3-ffmpeg",
      ":lib:ytdlp-chaquopy",
    )
  if ((path.startsWith(":core") || path.startsWith(":lib")) && path !in koverExemptAdapters) {
    apply(plugin = "org.jetbrains.kotlinx.kover")
    val optInOnly = path == ":lib:exsurge" && !exsurgeTestsRequested
    extensions.configure<kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension> {
      currentProject.sources.excludedSourceSets.add("testFixtures")
      reports {
        verify {
          rule {
            disabled.set(optInOnly)
            minBound(MIN_LOGIC_MODULE_COVERAGE_PERCENT)
          }
        }
      }
    }
  }
}

val cpdClasspath: Configuration by configurations.creating

dependencies {
  cpdClasspath(libs.pmd.cli)
  cpdClasspath(libs.pmd.kotlin)
}

val cpdSources = subprojects.map { it.layout.projectDirectory.dir("src/main").asFile }.filter { it.isDirectory }
val cpdReport = layout.buildDirectory.file("cpd/cpd.xml")
val cpdBaseline = layout.projectDirectory.file("config/cpd/baseline.txt")

val cpdRun = tasks.register<JavaExec>("cpdRun") {
  classpath = cpdClasspath
  mainClass.set("net.sourceforge.pmd.cli.PmdCli")
  inputs.files(cpdSources)
  outputs.file(cpdReport)
  doFirst { cpdReport.get().asFile.parentFile.mkdirs() }
  args(
    "cpd", "--language", "kotlin", "--minimum-tokens", "100", "--no-fail-on-violation", "--format", "xml",
    "--dir", cpdSources.joinToString(",") { it.path }, "--report-file", cpdReport.get().asFile.path,
  )
}

// In CI a new Gradle is downloaded by every job. Its checksum is pinned, so another try cannot let a wrong file in.
tasks.wrapper { retries = 2 }

tasks.register("cpdCheck") {
  group = "verification"
  description = "Fails on a block of duplicated Kotlin not already in config/cpd/baseline.txt."
  dependsOn(cpdRun)
  doLast {
    val root = rootDir
    val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(cpdReport.get().asFile)
    val found = (0 until doc.getElementsByTagName("duplication").length).map { i ->
      val dup = doc.getElementsByTagName("duplication").item(i) as org.w3c.dom.Element
      val files = dup.getElementsByTagName("file")
      val places = (0 until files.length).map { (files.item(it) as org.w3c.dom.Element) }
      places.map { java.io.File(it.getAttribute("path")).relativeTo(root).path }.sorted().joinToString(" | ") to
        places.joinToString(", ") { "${java.io.File(it.getAttribute("path")).relativeTo(root).path}:${it.getAttribute("line")}" }
    }
    val known = cpdBaseline.asFile.takeIf { it.isFile }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() && !it.startsWith("#") }.orEmpty().toSet()
    val fresh = found.filter { it.first !in known }
    if (fresh.isNotEmpty()) {
      throw GradleException(
        "New duplicated code (CPD, 100+ tokens). Reuse or move it to a shared module instead (CLAUDE.md):\n" +
          fresh.joinToString("\n") { "  - ${it.second}" },
      )
    }
    logger.lifecycle("cpd: ${found.size} known duplicate(s), none new")
  }
}

