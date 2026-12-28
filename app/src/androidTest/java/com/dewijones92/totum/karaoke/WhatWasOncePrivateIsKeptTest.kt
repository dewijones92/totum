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
            remember(ids = setOf("karaoke:tin-boat"), names = setOf("Tin"))
            remember(ids = setOf("karaoke:wool-lamp"), names = setOf("Wool lamp"))
            setAddress("")
        }

        val afterANewStart = PrefsKaraokeChoices(context, FILE).settings.value

        assertEquals("", afterANewStart.address)
        assertTrue(
            "${afterANewStart.secrets}",
            afterANewStart.secrets.containsAll(listOf("songs.example/sing", "karaoke:tin-boat", "karaoke:wool-lamp")),
        )
        assertEquals(setOf("Tin", "Wool lamp"), afterANewStart.names)
    }

    @Test
    fun namesThatTheFirstVersionKeptWithTheIdsAreStillKnownAsNames() {
        val ids = setOf("karaoke:tin-boat", "/tin-boat", "songs.example/sing", "songs.example")
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putStringSet("once_seen", ids + setOf("Tin", "無名 · Nobody")).commit()

        val read = PrefsKaraokeChoices(context, FILE).settings.value

        assertEquals(ids, read.onceSeen)
        assertEquals(setOf("Tin", "無名 · Nobody"), read.names)
    }

    /** "Dr. Nobody" could be an address by its look, so only the page can tell that it is a name. */
    @Test
    fun aNameThatLooksLikeAnAddressIsANameOnceThePageIsReadAgain() {
        val ids = setOf("karaoke:tin-boat", "/tin-boat")
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putStringSet("once_seen", ids + "Dr. Nobody").putStringSet("names_once_seen", setOf("Dr. Nobody")).commit()

        PrefsKaraokeChoices(context, FILE).remember(ids = ids, names = setOf("Dr. Nobody"))

        val read = PrefsKaraokeChoices(context, FILE).settings.value
        assertEquals(ids, read.onceSeen)
        assertEquals(setOf("Dr. Nobody"), read.names)
    }

    private companion object {
        const val FILE = "karaoke_test_only"
    }
}
