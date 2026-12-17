package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.SeekParameters
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class UnaskedRewindGuardTest {

    private val fake = SeekRecordingPlayer()
    private val guard = UnaskedRewindGuard { fake.player }

    private fun position(ms: Long) = Player.PositionInfo(
        Any(),
        0,
        MediaItem.Builder().setMediaId(FILM).build(),
        Any(),
        0,
        ms,
        ms,
        C.INDEX_UNSET,
        C.INDEX_UNSET,
    )

    private fun jumped(fromMs: Long, toMs: Long, reason: Int) =
        guard.onPositionDiscontinuity(position(fromMs), position(toMs), reason)

    @Test
    fun `a resume rewind the player adjusted to 0 is put back with an exact seek, and the player stays as it was`() {
        fake.seekParameters = SeekParameters.CLOSEST_SYNC

        jumped(629_856, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.EXACT, 629_856)), fake.seeks)
        assertEquals(SeekParameters.CLOSEST_SYNC, fake.seekParameters)
    }

    @Test
    fun `it is put back once, and a second adjustment to the same place is left so the guard cannot loop`() {
        jumped(2_303_769, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)
        jumped(0, 2_303_769, Player.DISCONTINUITY_REASON_SEEK)
        jumped(2_303_769, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.EXACT, 2_303_769)), fake.seeks)
    }

    @Test
    fun `an internal rewind to 0 is put back with an exact seek too, and the player stays as it was`() {
        fake.seekParameters = SeekParameters.CLOSEST_SYNC

        jumped(629_856, 0, Player.DISCONTINUITY_REASON_INTERNAL)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.EXACT, 629_856)), fake.seeks)
        assertEquals(SeekParameters.CLOSEST_SYNC, fake.seekParameters)
    }

    @Test
    fun `after the item changes and comes back, an adjustment to the same place is put back again`() {
        jumped(2_303_769, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)
        guard.onMediaItemTransition(MediaItem.Builder().setMediaId("another").build(), TRANSITION_AUTO)
        guard.onMediaItemTransition(MediaItem.Builder().setMediaId(FILM).build(), TRANSITION_SEEK)

        jumped(2_303_769, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)

        val putBack = SeekRecordingPlayer.Seek(SeekParameters.EXACT, 2_303_769)
        assertEquals(listOf(putBack, putBack), fake.seeks)
    }

    @Test
    fun `an internal rewind does not count as the one put-back an adjustment gets`() {
        jumped(2_303_769, 0, Player.DISCONTINUITY_REASON_INTERNAL)
        jumped(0, 2_303_769, Player.DISCONTINUITY_REASON_SEEK)

        jumped(2_303_769, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)

        val putBack = SeekRecordingPlayer.Seek(SeekParameters.EXACT, 2_303_769)
        assertEquals(listOf(putBack, putBack), fake.seeks)
    }

    @Test
    fun `an adjustment to 0 on an item that cannot seek is left alone`() {
        fake.seekable = false

        jumped(1_828_877, 0, Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)

        assertEquals(emptyList<SeekRecordingPlayer.Seek>(), fake.seeks)
    }

    @Test
    fun `a plain seek to the start is left alone`() {
        jumped(1_828_877, 0, Player.DISCONTINUITY_REASON_SEEK)

        assertEquals(emptyList<SeekRecordingPlayer.Seek>(), fake.seeks)
    }

    private companion object {
        const val FILM = "oQPMT8vC-FU"
        const val TRANSITION_AUTO = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        const val TRANSITION_SEEK = Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
    }
}
