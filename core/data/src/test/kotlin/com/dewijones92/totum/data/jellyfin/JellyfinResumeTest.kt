package com.dewijones92.totum.data.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinResumeTest {

    private fun remote(position: Long, at: Long, played: Boolean = false) =
        JellyfinProgress("a", positionMs = position, durationMs = 7_200_000, played = played, atMs = at)

    private fun local(position: Long?, at: Long?, played: Boolean = false) = LocalResume(position, at, played)

    @Test
    fun `the newer side wins, whichever it is`() {
        val phoneNewer = JellyfinResume.decide(local(600_000, at = 2_000), remote(60_000, at = 1_000))
        assertTrue(phoneNewer.reason, phoneNewer is ResumeVerdict.UseLocal)
        val piNewer = JellyfinResume.decide(local(60_000, at = 1_000), remote(600_000, at = 2_000))
        assertEquals(600_000L, (piNewer as ResumeVerdict.AdoptRemote).remote.positionMs)
    }

    @Test
    fun `a phone with nothing takes what Jellyfin has, and Jellyfin with nothing leaves the phone alone`() {
        assertTrue(JellyfinResume.decide(local(null, null), remote(60_000, at = 1_000)) is ResumeVerdict.AdoptRemote)
        assertTrue(JellyfinResume.decide(local(60_000, at = 1_000), remote(0, at = 0)) is ResumeVerdict.UseLocal)
        assertTrue(JellyfinResume.decide(local(60_000, at = 1_000), null) is ResumeVerdict.UseLocal)
    }

    @Test
    fun `positions within five seconds are the same story and nothing is adopted`() {
        val verdict = JellyfinResume.decide(local(60_000, at = 1_000), remote(63_000, at = 9_000))
        assertTrue(verdict.reason, verdict is ResumeVerdict.UseLocal)
    }

    @Test
    fun `a finished item on the newer side is adopted as finished`() {
        val verdict = JellyfinResume.decide(local(60_000, at = 1_000), remote(0, at = 5_000, played = true))
        assertTrue((verdict as ResumeVerdict.AdoptRemote).remote.played)
    }

    @Test
    fun `an equal time keeps the phone's, and a Jellyfin with no time never beats the phone`() {
        assertTrue(
            JellyfinResume.decide(local(60_000, at = 1_000), remote(600_000, at = 1_000)) is ResumeVerdict.UseLocal
        )
        assertTrue(JellyfinResume.decide(local(60_000, at = 1_000), remote(600_000, at = 0)) is ResumeVerdict.UseLocal)
    }
}
