package com.dewijones92.totum.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadingEmojiTest {

    private val failedMark = { reason: String -> "❌ $reason" }

    @Test
    fun everyEmojiGooglePhotosReasonsStartWithIsRecognised() {
        listOf(
            "🚫 Google sign-in came back with the wrong state; try again",
            "🌐 No browser could open Google Photos",
            "⌛ Google sign-in timed out; try again",
            "❌ Google gave no file for this item",
            "⚠️ Something odd",
            "⬇️ Importing",
            "ℹ️ Details",
        ).forEach { assertTrue(it, it.startsWithEmoji()) }
    }

    @Test
    fun plainTextIsNotAnEmojiStart() {
        listOf(
            "Sign-in didn't finish; tap to try again",
            "no sign-in here",
            "",
            "  ❌ indented",
            "404 not found",
            "(Google said no)",
        ).forEach { assertFalse(it, it.startsWithEmoji()) }
    }

    @Test
    fun aReasonThatCarriesItsOwnEmojiIsShownAsItIsSoTheCardHasOneEmojiNotTwo() {
        val wrongState = "🚫 Google sign-in came back with the wrong state; try again"

        assertEquals(wrongState, reasonWithOneEmoji(wrongState, failedMark))
        assertEquals(
            "❌ Google gave no file for this item",
            reasonWithOneEmoji("❌ Google gave no file for this item", failedMark)
        )
    }

    @Test
    fun aPlainReasonGetsTheFailureMark() {
        assertEquals(
            "❌ Sign-in didn't finish; tap to try again",
            reasonWithOneEmoji("Sign-in didn't finish; tap to try again", failedMark),
        )
    }
}
