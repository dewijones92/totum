package com.dewijones92.totum.browser.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.mozilla.geckoview.GeckoResult
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal const val SLOW_MS = 180_000L
internal const val PAGE_MS = 60_000L
private const val LOOK_MS = 200L
private const val DRAWN_MS = 1_500L
private const val FULL_QUALITY = 100

internal val app: BrowserApp
    get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BrowserApp

internal fun <T> onMain(ask: () -> T): T {
    var answer: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync { answer = runCatching(ask) }
    return answer!!.getOrThrow()
}

internal fun until(what: String, longestMs: Long = PAGE_MS, isSo: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + longestMs
    while (!onMain(isSo)) {
        if (SystemClock.uptimeMillis() > end) throw AssertionError("not after $longestMs ms: $what")
        Thread.sleep(LOOK_MS)
    }
}

internal fun <T> await(ask: () -> GeckoResult<T>): T? {
    var answer: Result<T?>? = null
    val done = CountDownLatch(1)
    onMain {
        ask().accept(
            {
                answer = Result.success(it)
                done.countDown()
            },
            {
                answer = Result.failure(it ?: IllegalStateException("no reason"))
                done.countDown()
            },
        )
    }
    check(done.await(PAGE_MS, TimeUnit.MILLISECONDS)) { "the engine did not answer" }
    return answer!!.getOrThrow()
}

internal fun shot(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    Thread.sleep(DRAWN_MS)
    val picture = instrumentation.uiAutomation.takeScreenshot() ?: return
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File)
        ?: File(instrumentation.targetContext.getExternalFilesDir(null), "shots")
    folder.mkdirs()
    File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, FULL_QUALITY, it) }
}

internal fun filesWith(words: String): List<String> {
    val context = app
    val needles = listOf(words.toByteArray(Charsets.UTF_8), words.toByteArray(Charsets.UTF_16LE))
    val folders = listOfNotNull(
        context.dataDir,
        context.createDeviceProtectedStorageContext().dataDir,
        context.getExternalFilesDir(null)?.parentFile,
    )
    return folders.flatMap { folder ->
        folder.walkTopDown().onEnter { it.name != "lib" }.filter(File::isFile)
            .filter { file -> words in file.path || needles.any { file.has(it) } }
            .map { it.relativeTo(folder).path }
            .toList()
    }
}

private fun File.has(needle: ByteArray): Boolean {
    val all = runCatching { readBytes() }.getOrNull() ?: return false
    var at = 0
    var alike = 0
    while (at < all.size && alike < needle.size) {
        if (all[at] == needle[alike]) {
            alike++
        } else {
            at -= alike
            alike = 0
        }
        at++
    }
    return alike == needle.size
}
