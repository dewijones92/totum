package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.playHandleFrom
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.domain.toStillOrNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneFilesTest {

    private val videoPath = "/storage/emulated/0/Movies/a.mp4"
    private val songPath = "/storage/emulated/0/Music/b.mp3"
    private val address = "http://192.168.1.20:8890/p/0123456789abcdef/media.mp4"

    private fun entry(kind: PhoneMediaKind, ref: String, path: String) = PhoneMediaEntry(
        kind = kind,
        key = PhoneMediaIds.keyOf(ref, path),
        title = "t$ref",
        path = path,
        uri = "content://media/external/video/media/$ref",
    )

    private val video: BackupItem = checkNotNull(
        entry(PhoneMediaKind.VIDEO, "1", videoPath).toPlayableOrNull()
    ).toBackup()
    private val song: BackupItem = checkNotNull(
        entry(PhoneMediaKind.AUDIO, "2", songPath).toPlayableOrNull()
    ).toBackup()
    private val podcast: BackupItem = PlayableItem(
        MediaItem(MediaItemId("ep1"), SourceId("feed"), "Episode", publishedAt = null, duration = null),
        PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/ep1.mp3")),
    ).toBackup()

    @Test
    fun `the path of a phone video and a phone song is found, anything else has none`() {
        assertEquals(videoPath, PhoneFiles.localPathOf(video))
        assertEquals(songPath, PhoneFiles.localPathOf(song))
        assertNull(PhoneFiles.localPathOf(podcast))
        assertTrue(PhoneFiles.carriesAFile(listOf(podcast, video)))
        assertFalse(PhoneFiles.carriesAFile(listOf(podcast)))
    }

    @Test
    fun `sharing swaps each phone file for its address and leaves everything else as it was`() = runBlocking {
        val asked = mutableListOf<String>()

        val result = PhoneFiles.share(listOf(podcast, video, song)) { path ->
            asked += path
            "http://192.168.1.20:8890/p/token-${asked.size}/media.bin"
        } as PhoneShare.Ready

        assertEquals(listOf(videoPath, songPath), asked)
        assertEquals(2, result.shared)
        assertEquals(podcast, result.items[0])
        assertEquals("http://192.168.1.20:8890/p/token-1/media.bin", result.items[1].mediaUrl)
        assertEquals("http://192.168.1.20:8890/p/token-2/media.bin", result.items[2].mediaUrl)
        assertEquals(listOf(video.itemId, song.itemId), result.items.drop(1).map { it.itemId })
    }

    @Test
    fun `a shared item is played from its address by the Pi and still remembers its file on the phone`() = runBlocking {
        val result = PhoneFiles.share(listOf(video)) { address } as PhoneShare.Ready

        val sent = result.items.single()
        val handle = playHandleFrom(sent.playbackType, sent.handle) as PlayHandle.Podcast
        assertEquals(address, handle.audioUrl?.value)
        assertEquals(videoPath, handle.localPath)
        assertEquals(videoPath, PhoneFiles.localPathOf(sent))
    }

    @Test
    fun `sharing an item that is already shared gives the same address and shares nothing new`() = runBlocking {
        val first = PhoneFiles.share(listOf(video)) { address } as PhoneShare.Ready
        val again = PhoneFiles.share(first.items) { address } as PhoneShare.Ready

        assertEquals(first.items, again.items)
    }

    @Test
    fun `a file the phone cannot share refuses the whole send with one line, naming the item`() = runBlocking {
        val result = PhoneFiles.share(listOf(video, song)) { path -> if (path == songPath) null else address }

        assertEquals(PhoneShare.Refused(song.itemId, PhoneFiles.COULD_NOT_SHARE), result)
    }

    @Test
    fun `a speaker refuses a photo and a screen does not`() {
        val photo = checkNotNull(entry(PhoneMediaKind.PHOTO, "3", "/DCIM/c.jpg").toStillOrNull("/cache/c.jpg"))
        val clip = checkNotNull(entry(PhoneMediaKind.VIDEO, "1", videoPath).toPlayableOrNull())

        assertEquals(StillPictures.NEEDS_A_SCREEN, StillPictures.refusal(TargetKind.SPEAKER, photo))
        for (kind in listOf(TargetKind.TV, TargetKind.CHROMECAST, TargetKind.BROWSER)) {
            assertNull(kind.name, StillPictures.refusal(kind, photo))
        }
        assertNull(StillPictures.refusal(TargetKind.SPEAKER, clip))
    }
}
