package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AResumeAsksWhereElseItWasWatchedTest {

    private data class Asked(val itemId: String, val positionMs: Long, val pausedMs: Long?)

    private var clock = 0L
    private val asked = mutableListOf<Asked>()
    private val rewind = ResumeRewind({ id, at, paused -> asked += Asked(id, at, paused) }, { clock })
    private val talk = ResumeFacts(talk = true, live = false, enabled = true)

    private fun moment(item: String, at: Long, playing: Boolean) =
        PlayerMoment(item, at, playWhenReady = playing, ended = false, focusLost = false)

    private fun pause(item: String = "a", at: Long = 600_000) =
        rewind.onChange(moment(item, at, playing = false), endOfItem = false, talk)

    private fun resume(item: String = "a", at: Long = 600_000, facts: ResumeFacts = talk) =
        rewind.onChange(moment(item, at, playing = true), endOfItem = false, facts)

    @Test
    fun `resuming a real pause asks from the place it was paused at, not the rewound one`() {
        pause()
        clock += 3_600_000

        val rewoundTo = resume()

        assertEquals(580_000L, rewoundTo)
        assertEquals(listOf(Asked("a", 600_000, 3_600_000)), asked)
    }

    @Test
    fun `it asks for music and with the rewind switched off too, because it is not about rewinding`() {
        listOf(talk.copy(talk = false), talk.copy(enabled = false)).forEach { facts ->
            pause()
            clock += 60_000
            resume(facts = facts)
        }

        assertEquals(2, asked.size)
    }

    @Test
    fun `a quick pause, a seek while paused, another item or a live stream does not ask`() {
        pause()
        clock += 1_000
        resume()

        pause()
        clock += 60_000
        resume(at = 900_000)

        pause(item = "a")
        clock += 60_000
        resume(item = "b")

        pause()
        clock += 60_000
        resume(facts = talk.copy(live = true))

        assertTrue("asked $asked", asked.isEmpty())
    }

    @Test
    fun `an app reopened on a paused item asks on the first play, once, with no length of pause`() {
        rewind.reopenedPausedOn("a")

        resume()
        assertEquals(listOf(Asked("a", 600_000, null)), asked)

        resume()
        assertEquals(1, asked.size)
    }

    @Test
    fun `an app reopened on one item and then given another does not ask about either`() {
        rewind.reopenedPausedOn("a")
        rewind.replacedBy("b")

        resume(item = "b", at = 0)
        resume(item = "a")

        assertTrue("asked $asked", asked.isEmpty())
    }
}
