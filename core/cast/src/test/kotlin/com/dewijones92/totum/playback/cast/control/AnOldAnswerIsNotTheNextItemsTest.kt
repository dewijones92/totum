package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
import org.junit.Test

/** The device is asked how it is, and before it answers Totum has gone on. */
class AnOldAnswerIsNotTheNextItemsTest {

    private var beforeItAnswers: () -> Unit = {}
    private val ended = mutableListOf<Boolean>()
    private val watch = RendererWatch(
        label = "TV",
        clock = { 0L },
        pollMs = 1_000L,
        polls = false,
        look = {
            beforeItAnswers()
            RendererSnapshot(RendererState.OVER, positionMs = 0, durationMs = null, errored = true)
        },
        seekNow = {},
    ).also { it.onEnded = { failed -> ended += failed } }

    private fun load() {
        watch.beforeLoad()
        watch.loaded(startAtMs = 0)
    }

    @Test
    fun `an error of the item before does not fail the next one, and after a stop it is told to nobody`() {
        load()
        beforeItAnswers = ::load
        watch.poll()
        assertEquals("the next item was loaded", emptyList<Boolean>(), ended)

        beforeItAnswers = { watch.stopped() }
        watch.poll()
        assertEquals("it was stopped", emptyList<Boolean>(), ended)

        beforeItAnswers = {}
        load()
        watch.poll()
        assertEquals("its own error counts", listOf(true), ended)
    }
}
