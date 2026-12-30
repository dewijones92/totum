package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TargetFeaturesTest {

    private val video = QueueEntry(
        PlayableItem(
            MediaItem(MediaItemId("aaaaaaaaaaa"), SourceId("c"), "Tin Stork", publishedAt = null, duration = null),
            PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=aaaaaaaaaaa")),
        ),
    ).toTargetEntry()
    private val song = BackupItem(
        "b",
        "feed",
        "A song",
        mediaUrl = "https://example.com/b.mp3",
        contentKind = "STANDARD",
        playbackType = "AUDIO",
    )

    private fun tv() = TargetState(Target("lg", "LG TV", TargetKind.TV), listOf(video), at = 0)

    private fun soundbar() = TargetState(
        Target("bar", "Soundbar", TargetKind.SPEAKER),
        listOf(TargetEntry(song)),
        at = 0
    )

    @Test
    fun `speed is never offered by a target, because the Pi has no speed action`() {
        assertEquals(Unavailable.NOT_OFFERED_BY_DEVICE, tv().gives(PlayerFeature.SPEED).whyNot)
        assertEquals(Unavailable.NOT_OFFERED_BY_DEVICE, soundbar().gives(PlayerFeature.SPEED).whyNot)
    }

    @Test
    fun `skip silences is unavailable on a picture target and offered on a speaker`() {
        assertEquals(Unavailable.PLAYS_THE_PICTURE, tv().gives(PlayerFeature.SKIP_SILENCE).whyNot)
        assertNull(soundbar().gives(PlayerFeature.SKIP_SILENCE).whyNot)
    }

    @Test
    fun `a speaker says that the silences of a song are kept`() {
        val music = soundbar().copy(entries = listOf(TargetEntry(song.copy(contentKind = "MUSIC"))))

        assertEquals(Unavailable.NOT_FOR_THIS_KIND, music.gives(PlayerFeature.SKIP_SILENCE).whyNot)
    }

    @Test
    fun `the Jellyfin app plays by itself, so nothing of the sound reaches it`() {
        val jellyfin = tv().copy(plays = TargetPlays.JELLYFIN_ONLY)
        val soundAndPicture = listOf(PlayerFeature.BOOST, PlayerFeature.SKIP_SILENCE, PlayerFeature.LISTEN_OR_WATCH)

        soundAndPicture.forEach {
            assertEquals("$it", Unavailable.NOT_OFFERED_BY_DEVICE, jellyfin.gives(it).whyNot)
        }
    }

    @Test
    fun `phone settings and phone-loaded tabs say so on every target`() {
        listOf(tv(), soundbar()).forEach { state ->
            assertEquals(Unavailable.PHONE_ONLY_SETTING, state.gives(PlayerFeature.AUTO_PLAY_NEXT).whyNot)
            assertEquals(Unavailable.PHONE_ONLY_SETTING, state.gives(PlayerFeature.FAST_START).whyNot)
            assertEquals(Unavailable.PHONE_ONLY_SETTING, state.gives(PlayerFeature.EXPLORE).whyNot)
            assertEquals(Unavailable.LOADS_ON_THIS_PHONE_ONLY, state.gives(PlayerFeature.RELATED).whyNot)
            assertEquals(Unavailable.LOADS_ON_THIS_PHONE_ONLY, state.gives(PlayerFeature.COMMENTS).whyNot)
        }
    }

    @Test
    fun `the map holds exactly the features that are unavailable`() {
        assertEquals(
            setOf(
                PlayerFeature.SPEED,
                PlayerFeature.SKIP_SILENCE,
                PlayerFeature.SECOND_CAPTIONS,
                PlayerFeature.NO_GAP,
                PlayerFeature.AUTO_PLAY_NEXT,
                PlayerFeature.FAST_START,
                PlayerFeature.EXPLORE,
                PlayerFeature.RELATED,
                PlayerFeature.COMMENTS,
            ),
            tv().unavailableFeatures().keys,
        )
        assertEquals(
            setOf(
                PlayerFeature.SPEED,
                PlayerFeature.SECOND_CAPTIONS,
                PlayerFeature.NO_GAP,
                PlayerFeature.AUTO_PLAY_NEXT,
                PlayerFeature.FAST_START,
                PlayerFeature.EXPLORE,
                PlayerFeature.RELATED,
                PlayerFeature.COMMENTS,
            ),
            soundbar().unavailableFeatures().keys,
        )
    }

    @Test
    fun `a volume nobody has reported is a bare percentage, never the words not known`() {
        assertEquals(VolumeWording.PERCENT_ONLY, tv().volumeWording)
        assertEquals(VolumeWording.HARDWARE, tv().copy(volumeMode = VolumeMode.HARDWARE).volumeWording)
        assertEquals(VolumeWording.SOFTWARE, tv().copy(volumeMode = VolumeMode.SOFTWARE).volumeWording)
    }
}
