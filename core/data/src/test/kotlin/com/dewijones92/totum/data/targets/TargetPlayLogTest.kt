package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetPlayLogTest {

    private val lg = Target("lg-tv", "LG TV", TargetKind.TV)

    private fun state(item: String?, playing: Boolean, starting: Boolean = false) = TargetState(
        lg,
        entries = listOfNotNull(
            item?.let {
                TargetEntry(
                    PlayableItem(
                        MediaItem(MediaItemId(it), SourceId("c"), "Film $it", publishedAt = null, duration = null),
                        PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$it.mp3")),
                    ).toBackup(),
                )
            },
        ),
        at = if (item == null) -1 else 0,
        playing = playing,
        starting = starting,
    )

    @Test
    fun `an item that starts playing on a device is a play on that device`() {
        val seen = TargetPlayLog.seen(emptyMap(), listOf(state("a", playing = true)))

        assertEquals(listOf("a"), seen.began.map { it.item.item.id.value })
        assertEquals(lg, seen.began.single().target)
        assertEquals(mapOf("lg-tv" to "a"), seen.playing)
    }

    @Test
    fun `the same item still playing on the next read is not a second play`() {
        val seen = TargetPlayLog.seen(mapOf("lg-tv" to "a"), listOf(state("a", playing = true)))

        assertTrue(seen.began.isEmpty())
    }

    @Test
    fun `a pause and a resume of the same item is not a new play`() {
        val paused = TargetPlayLog.seen(mapOf("lg-tv" to "a"), listOf(state("a", playing = false)))
        val resumed = TargetPlayLog.seen(paused.playing, listOf(state("a", playing = true)))

        assertEquals(mapOf("lg-tv" to "a"), paused.playing)
        assertTrue(resumed.began.isEmpty())
    }

    @Test
    fun `a different item taking over is a new play`() {
        val seen = TargetPlayLog.seen(mapOf("lg-tv" to "a"), listOf(state("b", playing = true)))

        assertEquals(listOf("b"), seen.began.map { it.item.item.id.value })
    }

    @Test
    fun `an item still starting is not logged until it is playing`() {
        val starting = TargetPlayLog.seen(emptyMap(), listOf(state("a", playing = true, starting = true)))
        val playing = TargetPlayLog.seen(starting.playing, listOf(state("a", playing = true)))

        assertTrue(starting.began.isEmpty())
        assertEquals(listOf("a"), playing.began.map { it.item.item.id.value })
    }

    @Test
    fun `a device with nothing loaded forgets what it was playing`() {
        val seen = TargetPlayLog.seen(mapOf("lg-tv" to "a"), listOf(state(null, playing = false)))

        assertTrue(seen.playing.isEmpty())
    }

    @Test
    fun `the same item played again after the queue emptied is a play again`() {
        val emptied = TargetPlayLog.seen(mapOf("lg-tv" to "a"), listOf(state(null, playing = false)))
        val again = TargetPlayLog.seen(emptied.playing, listOf(state("a", playing = true)))

        assertEquals(listOf("a"), again.began.map { it.item.item.id.value })
    }
}
