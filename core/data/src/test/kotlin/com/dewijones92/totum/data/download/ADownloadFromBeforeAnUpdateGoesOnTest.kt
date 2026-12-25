package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ADownloadFromBeforeAnUpdateGoesOnTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private data class Ask(val id: String, val audioOnly: Boolean, val most: Int?, val firm: Boolean)

    private val asks = mutableListOf<Ask>()

    private val alwaysTaller = object : DownloadStrategy {
        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
            download(item, target, audioOnly, maxHeight = null)

        override fun download(
            item: PlayableItem,
            target: File,
            audioOnly: Boolean,
            maxHeight: Int?,
        ): Flow<DownloadState> = flow {
            asks += Ask(item.item.id.value, audioOnly, maxHeight, heightIsFirm())
            target.writeText("video")
            emit(DownloadState.Downloaded(target.path, audioOnly, height = 1440))
        }
    }

    private fun item(id: String): PlayableItem =
        MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null).asPlayable()

    @Test
    fun `a waiting download and a replacement noted by an older version go on, each at its height`() = runTest {
        File(temp.root, "download-notes.txt").writeText(
            "height\twaiting\t720\nheight\tover-its-sound\t1080\nupgrade\tover-its-sound\t0\n",
        )
        val sound = temp.newFile("over-its-sound.m4a").apply { writeText("sound") }
        val store = InMemoryDownloadStore()
        store.put(item("waiting"), DownloadState.Downloading(0, null), audioOnly = false)
        store.put(item("over-its-sound"), DownloadState.Downloaded(sound.path, audioOnly = true), audioOnly = true)

        val manager = DefaultDownloadManager(
            temp.root,
            store,
            alwaysTaller,
            CoroutineScope(StandardTestDispatcher(testScheduler) + Job()),
        )
        assertEquals(emptyMap<MediaItemId, FailedUpgrade>(), manager.failedUpgrades.value)
        advanceUntilIdle()

        val expected = setOf(
            Ask("waiting", audioOnly = false, most = 720, firm = false),
            Ask("over-its-sound", audioOnly = false, most = 1080, firm = false),
        )
        assertEquals(expected, asks.toSet())
        assertEquals("each asked for once", 2, asks.size)
        listOf("waiting", "over-its-sound").forEach { id ->
            val landed = store.get(MediaItemId(id)) as DownloadState.Downloaded
            assertEquals("$id is a video now", false, landed.audioOnly)
            assertEquals("$id takes what comes", 1440, landed.height)
        }
        assertEquals(emptyMap<MediaItemId, FailedUpgrade>(), manager.failedUpgrades.value)
    }
}
