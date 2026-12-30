package com.dewijones92.totum.kids

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TheGameWaitsForTheVoiceTest {
    private val voice = SilentKidsVoice()

    private fun TestScope.sounds(fromMs: Long, untilMs: Long) = launch {
        delay(fromMs)
        voice.sounding.value = true
        delay(untilMs - fromMs)
        voice.sounding.value = false
    }

    @Test
    fun `with a voice that is done the game goes on after its own time`() = runTest {
        sounds(fromMs = 0, untilMs = 700)
        voice.settles(atLeastMs = 1_300)
        assertEquals(1_300L, currentTime)
    }

    @Test
    fun `a longer word is let out, and a breath after it`() = runTest {
        sounds(fromMs = 0, untilMs = 2_546)
        voice.settles(atLeastMs = 1_300)
        assertEquals(2_546 + A_BREATH_MS, currentTime)
    }

    @Test
    fun `a word that begins in the breath is waited for too`() = runTest {
        sounds(fromMs = 0, untilMs = 2_000)
        sounds(fromMs = 2_000 + A_BREATH_MS / 2, untilMs = 3_000)
        voice.settles(atLeastMs = 1_300)
        assertEquals(3_000 + A_BREATH_MS, currentTime)
    }

    @Test
    fun `a voice that never ends does not hold the game for good`() = runTest {
        voice.sounding.value = true
        voice.settles(atLeastMs = 1_300)
        assertEquals(1_300 + LONGEST_WAIT_MS, currentTime)
    }

    @Test
    fun `it is quiet when no word came for the whole time`() = runTest {
        sounds(fromMs = 0, untilMs = 1_000)
        sounds(fromMs = 1_200, untilMs = 2_000)
        voice.isQuiet(forMs = 450)
        assertEquals(2_450L, currentTime)
    }

    @Test
    fun `a voice that says nothing at all is waited for no longer than that time`() = runTest {
        voice.isQuiet(forMs = 450)
        assertEquals(450L, currentTime)
    }

    @Test
    fun `a voice that never comes to rest is not waited for for good`() = runTest {
        voice.sounding.value = true
        voice.isQuiet(forMs = 450)
        assertEquals(LONGEST_WAIT_MS, currentTime)
    }

    @Test
    fun `a row of beats is waited for to its last one, however long it is`() = runTest {
        repeat(40) { nth -> sounds(fromMs = nth * 600L, untilMs = nth * 600L + 400) }
        voice.isQuiet(forMs = 450)
        assertEquals(39 * 600L + 400 + 450, currentTime)
    }
}
