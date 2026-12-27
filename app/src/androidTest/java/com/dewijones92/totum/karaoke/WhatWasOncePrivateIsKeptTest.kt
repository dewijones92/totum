package com.dewijones92.totum.karaoke

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** After a new start a report still leaves out earlier pages and songs. The test has a file of its own. */
class WhatWasOncePrivateIsKeptTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun empty() {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun turningThePageOffForgetsNothingOfWhatAReportLeavesOut() {
        PrefsKaraokeChoices(context, FILE).apply {
            setAddress("https://songs.example/sing")
            remember(setOf("karaoke:tin-boat"))
            remember(setOf("karaoke:wool-lamp"))
            setAddress("")
        }

        val afterANewStart = PrefsKaraokeChoices(context, FILE).settings.value

        assertEquals("", afterANewStart.address)
        assertTrue(
            "${afterANewStart.secrets}",
            afterANewStart.secrets.containsAll(listOf("songs.example/sing", "karaoke:tin-boat", "karaoke:wool-lamp")),
        )
    }

    private companion object {
        const val FILE = "karaoke_test_only"
    }
}
