package com.dewijones92.totum.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetSegment
import com.dewijones92.totum.data.targets.TargetSkips
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class TargetPlaybackStateTest {

    private val film = BackupItem(
        "film-1",
        "feed",
        "Toy Story",
        author = "Pixar",
        thumbnailUrl = "https://example.com/film.jpg",
        mediaUrl = "https://example.com/film.mp4",
        contentKind = "STANDARD",
        playbackType = "VIDEO",
        handle = "https://www.youtube.com/watch?v=aaaaaaaaaaa",
        durationMs = 4_860_000,
    )
    private val face = ItemFace("Toy Story", HttpUrl.of("https://example.com/film.jpg"), null)

    private fun state(
        playing: Boolean = true,
        starting: Boolean = false,
        positionMs: Long = 61_000,
        sound: SoundSettings = SoundSettings(),
        captions: TargetCaptions = TargetCaptions(),
    ) = TargetState(
        Target("lg", "LG TV", TargetKind.TV),
        listOf(TargetEntry(film)),
        at = 0,
        playing = playing,
        starting = starting,
        positionMs = positionMs,
        durationMs = 4_860_000,
        sound = sound,
        captions = captions,
    )

    @Test
    fun `a target playing a film maps onto the one player state the phone's player reads`() {
        val mapped = state().toPlaybackState(face)!!

        assertEquals("film-1", mapped.itemId.value)
        assertEquals("Toy Story", mapped.title)
        assertEquals("Pixar", mapped.artist)
        assertEquals(MediaKind.VIDEO, mapped.kind)
        assertTrue(mapped.isPlaying)
        assertEquals(61_000L, mapped.positionMs)
        assertEquals(4_860_000L, mapped.durationMs)
    }

    @Test
    fun `the phone's own picture and speed are never claimed for a target`() {
        val mapped = state().toPlaybackState(face)!!

        assertFalse(mapped.hasVideo)
        assertEquals(1f, mapped.speed)
    }

    @Test
    fun `starting is shown as loading, not as playing, and still wants to play`() {
        val mapped = state(playing = false, starting = true).toPlaybackState(face)!!

        assertFalse(mapped.isPlaying)
        assertTrue(mapped.isBuffering)
        assertTrue(mapped.wantsToPlay)
    }

    @Test
    fun `a paused target wants nothing`() {
        val mapped = state(playing = false).toPlaybackState(face)!!

        assertFalse(mapped.isPlaying)
        assertFalse(mapped.wantsToPlay)
    }

    @Test
    fun `the target's sound settings and captions become the player's`() {
        val mapped = state(
            sound = SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO),
            captions = TargetCaptions(offered = listOf("en", "cy"), shown = "cy"),
        ).toPlaybackState(face)!!

        assertTrue(mapped.skipSilence)
        assertEquals(VolumeBoost.AUTO, mapped.volumeBoost)
        assertEquals(listOf("en", "cy"), mapped.subtitleChoices.map { it.languageCode })
        assertEquals("cy", mapped.subtitleLanguage)
    }

    @Test
    fun `a shielded item gives the player no author and no picture`() {
        val shielded = ItemFace("A film", HttpUrl.of("https://example.com/film.jpg"), null, shielded = true)

        val mapped = state().toPlaybackState(shielded)!!

        assertEquals("A film", mapped.title)
        assertNull(mapped.artist)
        assertNull(mapped.artworkUrl)
    }

    @Test
    fun `nothing playing maps to nothing`() {
        assertNull(TargetState(Target("lg", "LG TV", TargetKind.TV)).toPlaybackState(face))
    }

    @Test
    fun `the segments the Pi will skip mark the seek bar as the phone's own do`() {
        val told = TargetSkips(segments = listOf(TargetSegment(10_000, 20_000, "sponsor"), TargetSegment(9, 3)))

        val mapped = state().copy(skips = told).toPlaybackState(face)!!

        assertEquals(listOf(SkipSegment(10.seconds, 20.seconds, SkipCategory.SPONSOR)), mapped.skipSegments)
    }

    @Test
    fun `a Pi that says nothing about segments shows none`() {
        assertEquals(emptyList<SkipSegment>(), state().toPlaybackState(face)!!.skipSegments)
    }
}
