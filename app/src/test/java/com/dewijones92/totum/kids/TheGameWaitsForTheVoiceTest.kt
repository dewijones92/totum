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
}
