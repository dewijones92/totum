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

    fun assertNothingOf(secrets: List<String>) {
        assertNone(secrets, "the report", report)
        assertNone(secrets, "the backup", backup)
        assertNoStateOf(secrets)
    }

    /** For what the backup does hold. */
    fun assertNoStateOf(secrets: List<String>) = assertNone(secrets, "the state dump", state)

    private fun assertNone(secrets: List<String>, what: String, text: String) {
        assertTrue("$what is empty", text.length > SOME_TEXT)
        secrets.forEach { assertFalse("$what has it: $it", it in text) }
    }

    private companion object {
        const val SOME_TEXT = 50
    }
}
