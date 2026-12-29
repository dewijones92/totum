package com.dewijones92.totum.notifications

import com.dewijones92.totum.data.download.DownloadEvent
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPace
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnOldSpeedLeavesTheShadeTest {

    private val item = MediaItem(MediaItemId("a"), SourceId("s"), "Made up", publishedAt = null, duration = null)

    private fun facts(speed: Long?) = mapOf(item.id to DownloadFacts(pace = speed?.let { DownloadPace(it, 9) }))

    @Test
    fun `a download that stands still is drawn once more, without its speed`() = runTest(UnconfinedTestDispatcher()) {
        val events = MutableSharedFlow<DownloadEvent>()
        val facts = MutableStateFlow(facts(speed = null))
        val drawn = mutableListOf<Shade>()
        backgroundScope.launch { shades(events, facts).collect { drawn += it } }
        assertEquals("nothing runs", 0, drawn.size)

        events.emit(DownloadEvent(item, DownloadState.Downloading(5, 10)))
        facts.value = facts(speed = 3)
        facts.value = facts(speed = 4)
        assertEquals("a new speed waits for the next event", 1, drawn.size)
        events.emit(DownloadEvent(item, DownloadState.Downloading(6, 10)))
        assertEquals(4L, drawn.last().facts[item.id]?.pace?.bytesPerSecond)

        facts.value = facts(speed = null)

        assertEquals(3, drawn.size)
        assertNull(drawn.last().facts[item.id]?.pace)
        assertEquals("it still runs", listOf(item), drawn.last().notice.active)
    }
}
