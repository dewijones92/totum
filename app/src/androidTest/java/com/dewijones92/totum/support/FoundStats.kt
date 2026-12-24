package com.dewijones92.totum.support

import android.content.Context
import android.util.Log
import com.dewijones92.totum.di.AppContainer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile

internal class FoundStats private constructor(
    private val dir: File,
    private val lengths: Map<String, Long>,
    private val pending: String?,
) {

    fun putBack(app: AppContainer): String? {
        runBlocking { app.statsLog.all("a test") }
        var cut = 0
        dir.listFiles { file -> file.name.startsWith(EVENTS_PREFIX) }.orEmpty().forEach { file ->
            val was = lengths[file.name]
            if (was == null) {
                file.delete()
                cut++
            } else if (file.length() > was) {
                RandomAccessFile(file, "rw").use { it.setLength(was) }
                cut++
            }
        }
        val pendingFile = File(dir, PENDING)
        if (pendingFile.takeIf { it.exists() }?.readText() != pending) {
            if (pending == null) pendingFile.delete() else pendingFile.writeText(pending)
        }
        Log.i("LeavesTheAppAsItFound", "dewidebug stats: $cut file(s) cut back to the length they had")
        return null
    }

    companion object {
        private const val DIR = "stats"
        private const val EVENTS_PREFIX = "events-"
        private const val PENDING = "pending-listen.json"

        fun take(context: Context, app: AppContainer): FoundStats {
            runBlocking { app.statsLog.all("a test") }
            val dir = File(context.filesDir, DIR)
            val files = dir.listFiles { file -> file.name.startsWith(EVENTS_PREFIX) }.orEmpty()
            return FoundStats(
                dir = dir,
                lengths = files.associate { it.name to it.length() },
                pending = File(dir, PENDING).takeIf { it.exists() }?.readText(),
            )
        }
    }
}
