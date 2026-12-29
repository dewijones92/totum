package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.persisted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up songs and a made-up page. */
class KaraokeToldTest {

    private val page = KaraokePageAsk("https://songs.example/sing")

    private val song = BackupItem(
        itemId = "karaoke:tin-boat",
        sourceId = "karaoke",
        title = "Tin boat",
        author = "Nobody",
        thumbnailUrl = "https://songs.example/sing/songs/r7/tin-boat.jpg",
        mediaUrl = "https://songs.example/sing/songs/r7/with.mp4",
        contentKind = "MUSIC",
        playbackType = STORED.first,
        handle = STORED.second,
        durationMs = 60_000,
    )

    private val video = song.copy(itemId = "video-1", sourceId = "channel", title = "Tin boat, a repair")

    @Test
    fun `a song goes to the Pi by its id, without name, maker or address, and can still be played`() {
        val told = song.asTold()

        assertEquals(KaraokeIds.UNNAMED, told.title)
        assertNull(told.author)
        assertNull(told.mediaUrl)
        assertEquals("https://karaoke.totum.invalid/tin-boat", told.thumbnailUrl)
        assertEquals(60_000L, told.durationMs)
        assertTrue(told.toPlayable()?.handle is PlayHandle.Karaoke)
    }

    @Test
    fun `anything else goes as it is, and the page is told only with a song`() {
        val others = TargetQueueRequest(listOf(video), QueueMode.PLAY)

        assertSame(others, others.asTold(page))
        assertNull(others.asTold(page).karaoke)
        assertEquals(page, others.copy(items = listOf(video, song)).asTold(page).karaoke)
        assertEquals(video, others.copy(items = listOf(video, song)).asTold(page).items.first())
    }

    @Test
    fun `a sleep timer and an undone removal do not tell the name either`() {
        val sleep = TargetSleepAsk(SleepKind.AFTER_ITEMS, itemIds = listOf(song.itemId), title = "Tin boat")
        val timer = TargetControl(TargetAction.SLEEP, sleep = sleep)
        val back = TargetControl(TargetAction.EDIT, edit = QueueEdit.PutBack(song, at = 2))

        assertEquals(KaraokeIds.UNNAMED, timer.asTold(null).sleep?.title)
        assertEquals(QueueEdit.PutBack(song.asTold(), at = 2), back.asTold(null).edit)
        assertEquals("Tin boat", timer.copy(sleep = sleep.copy(itemIds = listOf("video-1"))).asTold(null).sleep?.title)
    }

    @Test
    fun `the name of a list goes along only when it is the app's own word for the karaoke page`() {
        val mine = TargetQueueRequest(listOf(video, song), QueueMode.PLAY, groupId = "list:1", groupTitle = "Tin boat")
        val back = QueueEdit.PutBack(song, at = 2, groupId = "list:1", groupTitle = "Tin boat")

        assertEquals("🎤", mine.asTold(page).groupTitle)
        assertEquals("list:1", mine.asTold(page).groupId)
        val own = mine.copy(groupId = KaraokeIds.SOURCE_NAME, groupTitle = "🎤 Karaoke")
        assertEquals("🎤 Karaoke", own.asTold(page).groupTitle)
        assertNull(mine.copy(groupId = null, groupTitle = null).asTold(page).groupTitle)
        assertEquals("Tin boat", mine.copy(items = listOf(video)).asTold(page).groupTitle)
        fun told(edit: QueueEdit) = TargetControl(TargetAction.EDIT, edit = edit).asTold(null).edit
        assertEquals("🎤", (told(back) as QueueEdit.PutBack).groupTitle)
        val mixed = QueueEdit.ShuffleTogether(listOf("video-1", song.itemId), "mix:1", "🔀 Tin boat", seed = 1)
        assertEquals(mixed.copy(title = "🎤"), told(mixed))
        val others = mixed.copy(ids = listOf("video-1", "video-2"))
        assertEquals(others, told(others))
    }

    @Test
    fun `the page's address is not in what a line of the log would say of it`() {
        assertFalse("songs.example" in "$page")
    }

    private companion object {
        val STORED = PlayHandle.Karaoke(requireNotNull(KaraokeSongId.parse("tin-boat"))).persisted()
    }
}
