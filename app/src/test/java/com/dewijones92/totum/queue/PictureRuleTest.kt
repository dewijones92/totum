package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.queue.SoundOrPicture.Picture
import com.dewijones92.totum.queue.SoundOrPicture.Sound
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.settings.PlaybackMode.AUDIO
import com.dewijones92.totum.settings.PlaybackMode.AUTO
import com.dewijones92.totum.settings.PlaybackMode.VIDEO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureRuleTest {

    private val preferences = InMemoryAppPreferences()
    private var metered = false
    private var on: PlaysOn? = null
    private val rule = PictureRule({ preferences.settings.value.playbackMode }, { metered }, { on })

    private val tv = PlaysOn("Living room", showsPictures = true)
    private val speaker = PlaysOn("Kitchen", showsPictures = false)
    private val film = item("film", MediaContentKind.STANDARD)
    private val song = item("song", MediaContentKind.MUSIC)

    private fun item(id: String, kind: MediaContentKind) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("s"),
        title = id,
        publishedAt = null,
        duration = null,
        mediaUrl = null,
        contentKind = kind,
    )

    private class Case(
        val where: PlaysOn?,
        val mode: PlaybackMode,
        val metered: Boolean,
        val film: SoundOrPicture,
        val song: SoundOrPicture,
    )

    @Test
    fun `where it plays, the mode and mobile data decide between sound and picture`() {
        val watching = Picture(PictureWhy.WATCHING)
        val screen = Picture(PictureWhy.SCREEN_THERE)
        val music = Sound(SoundWhy.MUSIC_ON_THE_PHONE)
        val data = Sound(SoundWhy.MOBILE_DATA)
        val noScreen = Sound(SoundWhy.NO_SCREEN_THERE)
        val cases = listOf(
            Case(null, AUTO, metered = false, watching, music),
            Case(null, AUTO, metered = true, data, music),
            Case(null, AUDIO, metered = false, Sound(SoundWhy.LISTEN_MODE), music),
            Case(null, VIDEO, metered = true, watching, music),
            Case(tv, AUTO, metered = false, screen, screen),
            Case(tv, AUDIO, metered = false, screen, screen),
            Case(tv, VIDEO, metered = false, screen, screen),
            Case(tv, AUTO, metered = true, data, data),
            Case(tv, AUDIO, metered = true, data, data),
            Case(tv, VIDEO, metered = true, screen, screen),
            Case(speaker, AUTO, metered = false, noScreen, noScreen),
            Case(speaker, VIDEO, metered = false, noScreen, noScreen),
        )
        cases.forEach { case ->
            on = case.where
            metered = case.metered
            preferences.setPlaybackMode(case.mode)
            val which = "on ${case.where?.device ?: "the phone"}, mode ${case.mode}, mobile data ${case.metered}"
            assertEquals("a film $which", case.film, rule.of(film))
            assertEquals("a song $which", case.song, rule.of(song))
        }
    }

    @Test
    fun `a karaoke song shows its words wherever there is a screen, also in Listen mode`() {
        val karaoke = item("karaoke:tin-boat", MediaContentKind.MUSIC)
        val words = Picture(PictureWhy.THE_WORDS_ARE_IN_IT)
        PlaybackMode.entries.forEach { mode ->
            preferences.setPlaybackMode(mode)
            on = null
            metered = false
            assertEquals("on the phone, mode $mode", words, rule.of(karaoke))
            metered = true
            val onMobileData = if (mode == VIDEO) words else Sound(SoundWhy.MOBILE_DATA)
            assertEquals("on mobile data, mode $mode", onMobileData, rule.of(karaoke))
            on = speaker
            assertEquals("on a speaker, mode $mode", Sound(SoundWhy.NO_SCREEN_THERE), rule.of(karaoke))
        }
        on = tv
        metered = false
        assertEquals(Picture(PictureWhy.SCREEN_THERE), rule.of(karaoke))
    }

    @Test
    fun `Listen pressed on a karaoke song counts for that song alone, and a picture asked for on mobile data comes`() {
        val karaoke = item("karaoke:tin-boat", MediaContentKind.MUSIC)
        val another = item("karaoke:wool-lamp", MediaContentKind.MUSIC)

        rule.choose(listen = true, preferences, karaoke)
        assertEquals(Sound(SoundWhy.LISTEN_PRESSED_FOR_THIS_SONG), rule.of(karaoke))
        assertEquals(Picture(PictureWhy.THE_WORDS_ARE_IN_IT), rule.of(another))
        assertEquals(AUTO, preferences.settings.value.playbackMode)

        rule.choose(listen = false, preferences, karaoke)
        assertEquals(Picture(PictureWhy.THE_WORDS_ARE_IN_IT), rule.of(karaoke))

        metered = true
        rule.wantsThePictureAgain(karaoke.id)
        assertEquals(Picture(PictureWhy.ASKED_FOR), rule.of(karaoke))
        assertEquals(Sound(SoundWhy.MOBILE_DATA), rule.of(another))
    }

    @Test
    fun `mobile data takes no picture away that does not come over it`() {
        on = tv
        metered = true

        assertEquals(Sound(SoundWhy.MOBILE_DATA), rule.of(film, overTheNetwork = true))
        assertEquals(Picture(PictureWhy.SCREEN_THERE), rule.of(film, overTheNetwork = false))
    }

    @Test
    fun `the picture asked for on mobile data is for that one item`() {
        on = tv
        metered = true

        rule.wantsThePictureAgain(film.id)

        assertEquals(Picture(PictureWhy.ASKED_FOR), rule.of(film))
        assertEquals(Sound(SoundWhy.MOBILE_DATA), rule.of(song))
    }

    @Test
    fun `Listen pressed on a TV holds until it is let go, and the phone's mode is left alone`() {
        preferences.setPlaybackMode(VIDEO)
        on = tv

        rule.choose(listen = true, preferences)
        assertEquals(VIDEO, preferences.settings.value.playbackMode)
        assertTrue(rule.listening())
        listOf(film, song).forEach { assertEquals(Sound(SoundWhy.LISTEN_PRESSED_THERE), rule.of(it)) }

        on = null
        rule.nowOn(null)
        assertFalse(rule.listening())
        assertEquals(Picture(PictureWhy.WATCHING), rule.of(film))

        on = tv
        rule.nowOn(tv)
        assertEquals("a new visit starts with the picture", Picture(PictureWhy.SCREEN_THERE), rule.of(film))
    }

    @Test
    fun `Watch pressed on a TV ends the listening there`() {
        on = tv
        rule.choose(listen = true, preferences)

        rule.choose(listen = false, preferences)

        assertEquals(Picture(PictureWhy.SCREEN_THERE), rule.of(film))
        assertEquals(AUTO, preferences.settings.value.playbackMode)
    }

    @Test
    fun `Listen and Watch are the mode when it plays on the phone or on a speaker`() {
        listOf(null, speaker).forEach { where ->
            on = where
            rule.choose(listen = true, preferences)
            assertEquals(AUDIO, preferences.settings.value.playbackMode)
            rule.choose(listen = false, preferences)
            assertEquals(VIDEO, preferences.settings.value.playbackMode)
        }
    }

    @Test
    fun `a picture that was given up on stays given up on, until it is asked for`() {
        on = tv
        rule.gaveUpOn(film.id)
        assertEquals(Sound(SoundWhy.PICTURE_GIVEN_UP), rule.of(film))

        rule.wantsThePictureAgain(film.id)
        assertEquals(Picture(PictureWhy.ASKED_FOR), rule.of(film))
    }

    @Test
    fun `a picture this phone cannot show is still shown on a TV, and tried here again after a fresh start or Watch`() {
        rule.cannotShowHere(film.id)
        assertEquals(Sound(SoundWhy.PICTURE_NOT_SHOWN_HERE), rule.of(film))
        assertEquals("of that item only", true, rule.of(song) != Sound(SoundWhy.PICTURE_NOT_SHOWN_HERE))

        on = tv
        assertEquals(Picture(PictureWhy.SCREEN_THERE), rule.of(film))

        on = null
        rule.wantsThePictureAgain(film.id)
        assertEquals(Picture(PictureWhy.WATCHING), rule.of(film))

        rule.cannotShowHere(film.id)
        rule.startsAfresh()
        assertEquals(Picture(PictureWhy.WATCHING), rule.of(film))
    }
}
