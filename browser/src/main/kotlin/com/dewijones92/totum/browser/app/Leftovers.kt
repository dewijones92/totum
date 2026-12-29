package com.dewijones92.totum.browser.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import java.io.File
import java.util.concurrent.Executors

internal class Leftovers(private val app: Application) {
    private val main = Handler(Looper.getMainLooper())
    private val sweeper = Executors.newSingleThreadExecutor { Thread(it, "sweeps-leftovers") }

    fun sweep(onSwept: (Boolean) -> Unit) {
        letGoOfClosedPages()
        sweeper.execute {
            val deleted = (1..ROUNDS).sumOf {
                Thread.sleep(BETWEEN_MS)
                thrownAway().count(File::delete)
            }
            BrowserLog.happened(Happened.LEFTOVERS_DELETED, deleted.toLong())
            val isClean = thrownAway().isEmpty()
            main.post { onSwept(isClean) }
        }
    }

    @Suppress("DEPRECATION")
    private fun letGoOfClosedPages() = app.onLowMemory()

    private fun thrownAway(): List<File> = app.cacheDir.listFiles().orEmpty()
        .flatMap { File(it, THROWN_AWAY).listFiles().orEmpty().toList() }

    private companion object {
        const val THROWN_AWAY = "cache2/doomed"
        const val ROUNDS = 8
        const val BETWEEN_MS = 250L
    }
}
