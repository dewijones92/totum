package com.dewijones92.totum.ui.library

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeRetry
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSectionCancelTest {

    private fun job(state: HomeJobState, retry: HomeRetry? = null) = HomeJob(
        "torrent:aaa:1",
        PlayableItem(
            MediaItem(MediaItemId("torrent:aaa:1"), SourceId("torrent"), "File", publishedAt = null, duration = null),
            PlayHandle.Podcast(),
        ).toBackup(),
        state,
        audioOnly = false,
        bytes = 1,
        totalBytes = 10,
        retry = retry,
    )

    private fun section(calls: MutableList<String>) = HomeSection(
        onCancel = { calls += "remove ${it.value}" },
        onStop = { calls += "stop ${it.value}" },
    )

    @Test
    fun `a Pi row that is still running is stopped through the one cancel path`() {
        listOf(
            job(HomeJobState.DOWNLOADING),
            job(HomeJobState.WAITING),
            job(HomeJobState.WAITING, HomeRetry(1, 3, 1L)),
        ).forEach { running ->
            val calls = mutableListOf<String>()

            section(calls).removeOrStop(running)

            assertEquals("a ${running.state} row", listOf("stop torrent:aaa:1"), calls)
        }
    }

    @Test
    fun `a Pi row that is done or failed is removed at home, never stopped`() {
        listOf(HomeJobState.DONE, HomeJobState.FAILED).forEach { finished ->
            val calls = mutableListOf<String>()

            section(calls).removeOrStop(job(finished))

            assertEquals("a $finished row", listOf("remove torrent:aaa:1"), calls)
        }
    }
}
