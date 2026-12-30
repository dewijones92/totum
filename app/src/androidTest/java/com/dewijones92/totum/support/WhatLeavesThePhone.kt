package com.dewijones92.totum.support

import android.content.Context
import com.dewijones92.totum.data.diagnostics.StateDump
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.AndroidBuildMemory
import com.dewijones92.totum.diagnostics.DiagnosticsStore
import com.dewijones92.totum.diagnostics.StateDumpSource
import com.dewijones92.totum.diagnostics.preferencesOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class WhatLeavesThePhone(context: Context, container: AppContainer, sentBy: String) {
    val report: String
    private val state: JsonObject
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
        state = StateDump.unpack(runBlocking { dump.gzipped() })
        backup = runBlocking { container.backupService.create() }.toString()
    }

    fun assertNothingOf(secrets: List<String>) {
        assertNone(secrets, "the report", report)
        assertNone(secrets, "the backup", backup)
        assertNoStateOf(secrets)
    }

    /** For what the backup does hold. */
    fun assertNoStateOf(secrets: List<String>) = assertNone(secrets, "the state dump", state.toString())

    /** By its key: the log says which files were left out, and an earlier log is in the next dump of the same run. */
    fun assertNoStateHasTheFile(name: String) {
        val files = (state.getValue("preferences") as JsonObject).keys
        assertTrue("the state dump has no preferences", files.isNotEmpty())
        assertFalse("the state dump has the file $name", name in files)
    }

    private fun assertNone(secrets: List<String>, what: String, text: String) {
        assertTrue("$what is empty", text.length > SOME_TEXT)
        secrets.forEach { assertFalse("$what has it: $it", it in text) }
    }

    private companion object {
        const val SOME_TEXT = 50
    }
}
