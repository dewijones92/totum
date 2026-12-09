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
            MediaItem(MediaItemId("aaaaaaaaaaa"), SourceId("c"), "Toy Story", publishedAt = null, duration = null),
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
        assertEquals(Unavailable.NOT_OFFERED_BY_DEVICE, tv().unavailable(PlayerFeature.SPEED))
        assertEquals(Unavailable.NOT_OFFERED_BY_DEVICE, soundbar().unavailable(PlayerFeature.SPEED))
    }

    @Test
    fun `skip silences is unavailable on a picture target and offered on a speaker`() {
        assertEquals(Unavailable.PLAYS_THE_PICTURE, tv().unavailable(PlayerFeature.SKIP_SILENCE))
        assertNull(soundbar().unavailable(PlayerFeature.SKIP_SILENCE))
    }

    @Test
    fun `phone settings and phone-loaded tabs say so on every target`() {
        listOf(tv(), soundbar()).forEach { state ->
            assertEquals(Unavailable.PHONE_ONLY_SETTING, state.unavailable(PlayerFeature.AUTO_PLAY_NEXT))
            assertEquals(Unavailable.PHONE_ONLY_SETTING, state.unavailable(PlayerFeature.FAST_START))
            assertEquals(Unavailable.PHONE_ONLY_SETTING, state.unavailable(PlayerFeature.EXPLORE))
            assertEquals(Unavailable.LOADS_ON_THIS_PHONE_ONLY, state.unavailable(PlayerFeature.RELATED))
            assertEquals(Unavailable.LOADS_ON_THIS_PHONE_ONLY, state.unavailable(PlayerFeature.COMMENTS))
        }
    }

    @Test
    fun `the map holds exactly the features that are unavailable`() {
        assertEquals(
            setOf(
                PlayerFeature.SPEED,
                PlayerFeature.SKIP_SILENCE,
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
