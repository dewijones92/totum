package com.dewijones92.totum.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToldToWaitTest {

    @Test
    fun `a bot check, a rate-limited session and our own back-off all say wait`() {
        listOf(
            "ERROR: [youtube] C6pdB9oikdo: Sign in to confirm you’re not a bot. Use --cookies-from-browser",
            "ERROR: [youtube] C6pdB9oikdo: Video unavailable. This content isn't available, try again later. " +
                "The current session has been rate-limited by YouTube for up to an hour. It is recommended to use " +
                "`-t sleep` to add a delay between video requests to avoid exceeding the rate limit.",
            "anonymous YouTube is backing off after a bot check",
        ).forEach { assertTrue(it, toldToWait(it)) }
    }

    @Test
    fun `a video that is not there, or a line that broke, does not`() {
        listOf(
            "ERROR: [youtube] C6pdB9oikdo: Video unavailable",
            "ERROR: [youtube] C6pdB9oikdo: Video unavailable. This video is no longer available",
            "ERROR: [youtube] C6pdB9oikdo: Private video. Sign in if you've been granted access",
            "HTTP Error 403: Forbidden",
            "Read timed out",
        ).forEach { assertFalse(it, toldToWait(it)) }
    }
}
