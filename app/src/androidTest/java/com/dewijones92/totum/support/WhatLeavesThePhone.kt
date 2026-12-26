package com.dewijones92.totum.support

import android.content.Context
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.AndroidBuildMemory
import com.dewijones92.totum.diagnostics.DiagnosticsStore
import com.dewijones92.totum.diagnostics.StateDumpSource
import com.dewijones92.totum.diagnostics.preferencesOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.util.zip.GZIPInputStream

class WhatLeavesThePhone(context: Context, container: AppContainer, sentBy: String) {
    val report: String
    private val state: String
    private val backup: String

    init {
        val waiting = DiagnosticsStore.pending(context).toSet()
        container.sendDiagnostics("written by $sentBy")
        report = DiagnosticsStore.pending(context).first { it !in waiting }.readText()
        val dump = StateDumpSource(
            inputs = { reading -> checkNotNull(container.askStateSource).inputs(reading) },
            preferences = { preferencesOf(context) },
            installId = { "test" },
            memory = AndroidBuildMemory(context),
        )
        val zipped = runBlocking { dump.gzipped() }
        state = GZIPInputStream(zipped.inputStream()).bufferedReader().use { it.readText() }
        backup = runBlocking { container.backupService.create() }.toString()
    }

    fun assertNothingOf(secrets: List<String>) =
        mapOf("the report" to report, "the state dump" to state, "the backup" to backup).forEach { (what, text) ->
            assertTrue("$what is empty", text.length > SOME_TEXT)
            secrets.forEach { assertFalse("$what has it: $it", it in text) }
        }

    private companion object {
        const val SOME_TEXT = 50
    }
}
