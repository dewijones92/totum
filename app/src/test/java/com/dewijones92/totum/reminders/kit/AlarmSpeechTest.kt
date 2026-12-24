package com.dewijones92.totum.reminders.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmSpeechTest {
    private val opened = mutableListOf<Engine>()
    private var answerAtOnce: Boolean? = null
    private val speech = AlarmSpeech("test") { onReady ->
        answerAtOnce?.let(onReady)
        Engine(onReady).also(opened::add)
    }
    private var done = 0

    @Test
    fun `an alarm dismissed while speech is starting says nothing`() {
        speech.speak("Time to get up", 1f) { done++ }
        speech.stop()
        opened.single().ready(true)

        assertEquals(emptyList<String>(), opened.single().said)
        assertFalse(speech.speaking)
        assertEquals(0, done)
    }

    @Test
    fun `an engine that is ready only after the ringer has gone stays silent and is let go`() {
        speech.speak("Time to get up", 1f) { done++ }
        speech.shutdown()
        opened.single().ready(true)

        assertEquals(emptyList<String>(), opened.single().said)
        assertEquals(1, opened.single().shutdowns)
    }

    @Test
    fun `the next alarm speaks its own line on the engine that was already starting`() {
        speech.speak("Time to get up", 1f) { done++ }
        speech.stop()
        speech.speak("Take the bins out", 1f) { done++ }
        opened.single().ready(true)

        assertEquals(listOf("Take the bins out"), opened.single().said)
        assertTrue(speech.speaking)
        opened.single().finish()
        assertFalse(speech.speaking)
        assertEquals(1, done)
    }

    @Test
    fun `a line that finishes late does not end the one after it`() {
        speech.speak("Time to get up", 1f) { done++ }
        opened.single().ready(true)
        val late = opened.single().last()
        speech.stop()
        speech.speak("Take the bins out", 1f) { done++ }
        late()

        assertTrue(speech.speaking)
        assertEquals(0, done)
    }

    @Test
    fun `an engine that will not start ends the line, and the next line tries a new one`() {
        speech.speak("Time to get up", 1f) { done++ }
        opened.single().ready(false)

        assertEquals(1, done)
        assertFalse(speech.speaking)
        assertEquals(1, opened.single().shutdowns)
        speech.speak("Time to get up", 1f) { done++ }
        opened.last().ready(true)
        assertEquals(listOf("Time to get up"), opened.last().said)
    }

    @Test
    fun `a phone with no speech engine, which answers at once, ends the line`() {
        answerAtOnce = false
        speech.speak("Time to get up", 1f) { done++ }

        assertEquals(1, done)
        assertFalse(speech.speaking)
        assertEquals(1, opened.single().shutdowns)
    }

    private class Engine(val ready: (Boolean) -> Unit) : SpeechEngine {
        val said = mutableListOf<String>()
        var shutdowns = 0
        private var onDone: () -> Unit = {}

        fun finish() = onDone()

        fun last(): () -> Unit = onDone

        override fun utter(text: String, volume: Float, onDone: () -> Unit): Boolean {
            said += text
            this.onDone = onDone
            return true
        }

        override fun stop() = Unit

        override fun shutdown() {
            shutdowns++
        }
    }
}
