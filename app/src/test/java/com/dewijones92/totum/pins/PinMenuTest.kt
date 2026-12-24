package com.dewijones92.totum.pins

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinMenuTest {

    private val trainVideo = PlayableItem(
        MediaItem(MediaItemId("trainVideo1"), SourceId("yt"), "Trains", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=trainVideo1")),
    )
    private val album = Pin.Album("MPREb_album", "Pablo", null)
    private val artist = Pin.Artist("UCartist", "Miss Rachel", null, radioPlaylistId = "RDartist")
    private val radio = Pin.Radio(videoId = "seedseedsee", playlistId = "RDseed", title = "Radio", artUrl = null)

    @Test
    fun `an album tile offers the whole album set and the common actions`() {
        assertEquals(
            listOf(
                PinAction.PLAY, PinAction.SHUFFLE, PinAction.PLAY_NEXT, PinAction.ADD_TO_QUEUE,
                PinAction.START_RADIO, PinAction.START_DISCOVER, PinAction.GO_TO_ALBUM, PinAction.GO_TO_ARTIST,
                PinAction.SAVE_ALBUM,
                PinAction.TOGGLE_PIN, PinAction.ADD_TO_HOME,
            ),
            pinMenuFor(album, inRecent = false),
        )
    }

    @Test
    fun `every pin that starts a station asks where it goes, on a tap and from the tile menu`() {
        val discover = Pin.Discover("UCartist", "Miss Rachel", "Seed song", null)
        listOf(radio, discover, artist).forEach { pin ->
            assertTrue("${pin.key} tap", pin.playsARun)
        }
        listOf(
            PinAction.START_RADIO,
            PinAction.START_DISCOVER,
            PinAction.ARTIST_RADIO,
            PinAction.RESTART_RADIO,
            PinAction.RESTART_DISCOVER,
        ).forEach { action ->
            assertTrue("$action", action.asksWhereItGoes(album))
        }
    }

    @Test
    fun `the actions that only navigate, save or follow never ask`() {
        listOf(
            PinAction.GO_TO_ALBUM,
            PinAction.GO_TO_ARTIST,
            PinAction.GO_TO_SEED,
            PinAction.SAVE_ALBUM,
            PinAction.FOLLOW_ARTIST,
            PinAction.TOGGLE_PIN,
            PinAction.ADD_TO_HOME,
        ).forEach { action -> assertFalse("$action", action.asksWhereItGoes(album)) }
    }

    @Test
    fun `Rearrange is offered beside Unpin, and only when there is something to rearrange`() {
        val offered = pinMenuFor(album, inRecent = false, canRearrange = true)

        assertEquals(PinAction.TOGGLE_PIN, offered[offered.indexOf(PinAction.REARRANGE) - 1])
        assertFalse(PinAction.REARRANGE in pinMenuFor(album, inRecent = true))
        assertFalse("it moves pins, it plays nothing", PinAction.REARRANGE.asksWhereItGoes(album))
    }

    @Test
    fun `only a Recently tile can be removed from Recently`() {
        assertTrue(PinAction.REMOVE_FROM_RECENT in pinMenuFor(album, inRecent = true))
        assertFalse(PinAction.REMOVE_FROM_RECENT in pinMenuFor(album, inRecent = false))
    }

    @Test
    fun `an artist known only by name cannot be shuffled or followed, but radio and go-to stay`() {
        val byName = artist.copy(browseId = null)
        assertEquals(
            listOf(PinAction.ARTIST_RADIO, PinAction.GO_TO_ARTIST, PinAction.TOGGLE_PIN, PinAction.ADD_TO_HOME),
            pinMenuFor(byName, inRecent = false),
        )
    }

    @Test
    fun `a Discover button sits beside every Radio one, wherever the seed can be walked from`() {
        assertTrue(PinAction.START_DISCOVER in pinMenuFor(album, inRecent = false))
        assertTrue(PinAction.START_DISCOVER in pinMenuFor(artist, inRecent = false))
        assertFalse(PinAction.START_DISCOVER in pinMenuFor(artist.copy(browseId = null), inRecent = false))
        assertTrue(PinAction.START_DISCOVER in pinMenuFor(radio, inRecent = false))
        assertFalse(PinAction.START_DISCOVER in pinMenuFor(radio.copy(videoId = null), inRecent = false))
        val songs = Pin.ArtistSongs("MPAD", null, "Miss Rachel", null, artistId = "UCartist")
        assertTrue(PinAction.START_DISCOVER in pinMenuFor(songs, inRecent = false))
    }

    @Test
    fun `a Discover tile restarts and goes to its artist`() {
        val discover = Pin.Discover("UCartist", "Miss Rachel", "Seed song", null)
        assertEquals(
            listOf(PinAction.RESTART_DISCOVER, PinAction.GO_TO_ARTIST, PinAction.TOGGLE_PIN, PinAction.ADD_TO_HOME),
            pinMenuFor(discover, inRecent = false),
        )
    }

    @Test
    fun `a radio restarts and goes to its seed only when it has one`() {
        assertTrue(PinAction.GO_TO_SEED in pinMenuFor(radio, inRecent = false))
        assertFalse(PinAction.GO_TO_SEED in pinMenuFor(radio.copy(videoId = null), inRecent = false))
    }

    @Test
    fun `a song tile has no tile menu of its own, so the song menu opens instead`() {
        val video = pinMenuFor(Pin.of(trainVideo), inRecent = true)
        assertEquals(
            listOf(
                PinAction.TOGGLE_PIN,
                PinAction.ADD_TO_HOME,
                PinAction.ADD_TO_HOME_LOCKED,
                PinAction.REMOVE_FROM_RECENT
            ),
            video,
        )
        val song = trainVideo.copy(item = trainVideo.item.copy(contentKind = MediaContentKind.MUSIC))
        assertEquals(
            "a song is never locked for a child",
            listOf(PinAction.TOGGLE_PIN, PinAction.ADD_TO_HOME, PinAction.REMOVE_FROM_RECENT),
            pinMenuFor(Pin.of(song), inRecent = true),
        )
    }

    @Test
    fun `an artist with no id and no radio cannot be pinned, because the pin could never play`() {
        assertEquals(
            listOf(PinAction.GO_TO_ARTIST),
            pinMenuFor(artist.copy(browseId = null, radioPlaylistId = null), inRecent = false),
        )
    }
}
