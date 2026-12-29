package com.dewijones92.totum.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class SoundDecoderWatchTest {

    private var itemId = "torrent:abc:7"
    private var remote = false
    private var sound = emptyList<SoundTrackSeen>()
    private var picture = true
    private val events = mutableListOf<PlaybackEvent.CouldNotPlay>()

    private val player: Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getCurrentMediaItem" -> item(itemId)
                "getCurrentPosition" -> 1_200L
                "getDeviceInfo" -> DeviceInfo.Builder(
                    if (remote) DeviceInfo.PLAYBACK_TYPE_REMOTE else DeviceInfo.PLAYBACK_TYPE_LOCAL,
                ).build()
                else -> error("the watch asked the player for ${method.name}")
            }
        } as Player

    private val watch = SoundDecoderWatch({ player }, { sound }, { picture }) { events += it }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun tracksAre(vararg tracks: SoundTrackSeen) {
        sound = tracks.toList()
        watch.onTracksChanged(Tracks.EMPTY)
    }

    private fun moveTo(id: String, reason: Int) {
        itemId = id
        watch.onMediaItemTransition(item(id), reason)
    }

    private fun play(wanted: Boolean) =
        watch.onPlayWhenReadyChanged(wanted, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)

    private val ac4 = SoundTrackSeen("AC-4", decodable = false)
    private val dts = SoundTrackSeen("DTS", decodable = false)
    private val aac = SoundTrackSeen("AAC", decodable = true)

    @Test
    fun `a file whose only sound has no decoder plays silent, and says which format`() {
        assertEquals(SoundChoice.Silent("AC-4"), SoundChoice.of(listOf(ac4)))
        assertEquals(SoundChoice.Silent("AC-4, DTS"), SoundChoice.of(listOf(ac4, dts, ac4)))
    }

    @Test
    fun `another track that plays in place of the first says both formats`() {
        assertEquals(SoundChoice.AnotherTrack("AC-4", "AAC"), SoundChoice.of(listOf(ac4, aac.copy(playing = true))))
    }

    @Test
    fun `a default track with no decoder is passed over wherever it stands in the file`() {
        val tracks = listOf(aac.copy(playing = true), ac4.copy(isDefault = true))

        assertEquals(SoundChoice.AnotherTrack("AC-4", "AAC"), SoundChoice.of(tracks))
    }

    @Test
    fun `a track with no decoder that would not have been picked anyway is not mentioned`() {
        assertEquals(SoundChoice.NothingToSay, SoundChoice.of(listOf(aac.copy(playing = true), ac4)))
        assertEquals(
            SoundChoice.NothingToSay,
            SoundChoice.of(listOf(ac4, aac.copy(playing = true, isDefault = true))),
        )
    }

    @Test
    fun `no sound track, and a sound that could play but is not selected, say nothing`() {
        assertEquals(SoundChoice.NothingToSay, SoundChoice.of(emptyList()))
        assertEquals(SoundChoice.NothingToSay, SoundChoice.of(listOf(ac4, aac)))
    }

    @Test
    fun `a silent file is told once, however often its tracks are announced`() {
        repeat(3) { tracksAre(ac4) }

        val event = events.single()
        assertEquals("torrent:abc:7", event.itemId.value)
        assertEquals(PlaybackProblem.NoDecoderForSound("AC-4", instead = null), event.problem)
        assertFalse(event.hasSound)
    }

    @Test
    fun `with no picture either nothing of it plays, and each start of it says so`() {
        picture = false
        repeat(2) { tracksAre(ac4) }

        val event = events.single()
        assertEquals(PlaybackProblem.CannotDecode(TrackKind.AUDIO, "AC-4", "NO_SOUND_DECODER"), event.problem)
        assertFalse(event.hasSound)

        moveTo("torrent:abc:7", Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        tracksAre(ac4)
        assertEquals(2, events.size)
    }

    @Test
    fun `play on an item that was stopped because nothing of it plays says so again`() {
        picture = false
        tracksAre(ac4)

        play(false)
        assertEquals(1, events.size)
        play(true)
        assertEquals(2, events.size)
    }

    @Test
    fun `an item started after one that was stopped is judged by its own tracks, not by those before it`() {
        picture = false
        tracksAre(ac4)
        play(false)

        moveTo("torrent:abc:8", Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        play(true)
        assertEquals("the tracks were still the last item's", listOf("torrent:abc:7"), events.map { it.itemId.value })
        tracksAre(aac.copy(playing = true))
        watch.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals("its sound plays", listOf("torrent:abc:7"), events.map { it.itemId.value })

        moveTo("torrent:abc:9", Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        tracksAre(dts)
        assertEquals(listOf("torrent:abc:7", "torrent:abc:9"), events.map { it.itemId.value })
        assertEquals(PlaybackProblem.CannotDecode(TrackKind.AUDIO, "DTS", "NO_SOUND_DECODER"), events.last().problem)
    }

    @Test
    fun `one crossover that is announced twice is told once, also when nothing of the item plays`() {
        picture = false
        sound = listOf(ac4)
        repeat(2) { moveTo("torrent:abc:8", Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) }

        assertEquals(listOf("torrent:abc:8"), events.map { it.itemId.value })
    }

    @Test
    fun `play on a film without its sound says nothing new`() {
        tracksAre(ac4)

        play(true)

        assertEquals(1, events.size)
    }

    @Test
    fun `an item without a picture whose other track plays is only told of`() {
        picture = false
        tracksAre(ac4, aac.copy(playing = true))

        assertEquals(PlaybackProblem.NoDecoderForSound("AC-4", instead = "AAC"), events.single().problem)
    }

    @Test
    fun `a file that plays its other track is told so, and still has sound`() {
        tracksAre(ac4, aac.copy(playing = true))

        val event = events.single()
        assertEquals(PlaybackProblem.NoDecoderForSound("AC-4", instead = "AAC"), event.problem)
        assertTrue(event.hasSound)
    }

    @Test
    fun `the same item starting again is not told twice, and the next item is judged afresh`() {
        tracksAre(ac4)
        moveTo("torrent:abc:7", Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        tracksAre(ac4)
        moveTo("torrent:abc:8", Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        tracksAre(ac4)

        assertEquals(listOf("torrent:abc:7", "torrent:abc:8"), events.map { it.itemId.value })
    }

    @Test
    fun `an item that follows by itself with the very same tracks is told though no track change is announced`() {
        tracksAre(ac4, aac.copy(playing = true))
        moveTo("torrent:abc:8", Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)

        assertEquals(listOf("torrent:abc:7", "torrent:abc:8"), events.map { it.itemId.value })
    }

    @Test
    fun `an item skipped to is told once it is ready, not from the tracks of the item before it`() {
        tracksAre(ac4)
        moveTo("torrent:abc:8", Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        assertEquals(1, events.size)

        watch.onPlaybackStateChanged(Player.STATE_READY)

        assertEquals(listOf("torrent:abc:7", "torrent:abc:8"), events.map { it.itemId.value })
    }

    @Test
    fun `a receiver decodes the sound itself, so nothing is said while casting`() {
        remote = true

        tracksAre(ac4)

        assertTrue(events.isEmpty())
    }
}
