package com.dewijones92.totum.ui.player

import androidx.compose.runtime.mutableStateOf
import com.dewijones92.totum.common.AudioTrackTag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.TrackVolumes
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.SubtitleChoice
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class PlayerControlsParityTest {

    @Test
    fun `every player control declares a fullscreen placement and only dismiss is windowed only`() {
        val all = PlayerControl.all
        assertEquals(all.size, all.toSet().size)
        val windowedOnly = mutableListOf<PlayerControl>()
        all.forEach { control ->
            val category = when (control) {
                is StageControl -> "stage"
                is SoundSpeedControl -> "sound"
                is PictureCaptionControl -> "picture"
                is PlaybackToolControl -> "tools"
                is SheetActionControl -> "actions"
            }
            assertTrue(category.isNotEmpty())
            when (val placement = control.fullscreenPlacement) {
                FullscreenPlacement.OverlayBar,
                FullscreenPlacement.ControlsSheetHeader,
                is FullscreenPlacement.ControlsSheet,
                is FullscreenPlacement.OverlayAndSheet,
                -> assertTrue(placement.isReachableInFullscreen)
                is FullscreenPlacement.WindowedOnly -> {
                    assertFalse(placement.isReachableInFullscreen)
                    assertTrue(placement.reason.isNotBlank())
                    windowedOnly += control
                }
            }
        }
        assertEquals(listOf<PlayerControl>(StageControl.DISMISS), windowedOnly)
    }

    @Test
    fun `every windowed quick strip and secondary control is present in the fullscreen controls sheet`() {
        val inSheet = FullscreenControlGroup.entries.flatMap(::fullscreenSheetControls).toSet()

        WindowedQuickStripControls.forEach { control ->
            assertTrue("$control must be in the fullscreen controls sheet", control in inSheet)
        }
        WindowedSecondaryControls.forEach { control ->
            assertTrue("$control must be in the fullscreen controls sheet", control in inSheet)
        }
        assertTrue(SoundSpeedControl.SKIP_SILENCE in inSheet)
    }

    @Test
    fun `fullscreen groups hide empty sections and show every group when capabilities are available`() {
        val minimal = visibleFullscreenGroups(PlayerControlAvailability(hasCast = false))
        assertEquals(
            listOf(FullscreenControlGroup.SOUND_AND_SPEED, FullscreenControlGroup.PLAYBACK_AND_TOOLS),
            minimal.map { it.first },
        )
        assertEquals(
            listOf<PlayerControl>(
                SoundSpeedControl.SPEED,
                SoundSpeedControl.SKIP_SILENCE,
                SoundSpeedControl.VOLUME_BOOST,
            ),
            minimal.first().second,
        )

        val full = visibleFullscreenGroups(
            PlayerControlAvailability(
                hasQualityChoices = true,
                hasAudioTrackChoices = true,
                hasSubtitles = true,
                canListenOrWatch = true,
                hasSinger = true,
                hasVolumes = true,
                hasTrail = true,
                hasMoments = true,
                hasKidLock = true,
                hasChapters = true,
                hasWatchActions = true,
                hasScreenTargets = true,
                hasCast = true,
                hasMore = true,
                hasLock = true,
            ),
        )
        assertEquals(FullscreenControlGroup.entries, full.map { it.first })
        assertEquals(
            listOf<PlayerControl>(SheetActionControl.PLAY_ON_SCREEN, SheetActionControl.CAST),
            fullscreenSheetHeaderControls(),
        )
    }

    @Test
    fun `surface controls availability reflects live playback state and optional capabilities`() {
        val state = sampleState(
            chapters = listOf(Chapter(0.seconds, "Opening"), Chapter(5.minutes, "Harbour")),
            subtitles = listOf(SubtitleChoice("en", "English")),
        )
        val quality = QualityControl(
            options = listOf(quality("1080", 1080), quality("720", 720)),
            selectedId = "1080",
            onSelect = {},
            canListen = true,
            audioTracks = listOf(AudioTrackTag("en", original = true), AudioTrackTag("cy", dubbed = true)),
        )
        val controls = PlayerSurfaceControls(
            state = state,
            settings = VideoSettings(
                quality = quality,
                speed = state.speed,
                onSetSpeed = {},
                subtitles = state.subtitleChoices,
            ),
            quality = quality,
            sleepTimer = mutableStateOf(SleepTimerState.Off),
            toggles = PlaybackToggles(onKidLock = {}, singer = SingerSwitch(true) {}, volumes = volumes {}),
            watchActions = WatchActions.ReadOnly.copy(canAct = true),
            onStartSleep = {},
            onStopSleepAfterItem = {},
            onCancelSleep = {},
            onSetSpeed = {},
            onSeekTo = {},
            onMore = {},
        )

        val available = controls.availability(
            hasTrail = true,
            hasMoments = true,
            hasScreenTargets = true,
            hasLock = true,
        )
        assertTrue(available.hasQualityChoices)
        assertTrue(available.hasAudioTrackChoices)
        assertTrue(available.hasSubtitles)
        assertTrue(available.canListenOrWatch)
        assertTrue(available.hasSinger)
        assertTrue(available.hasVolumes)
        assertTrue(available.hasTrail)
        assertTrue(available.hasMoments)
        assertTrue(available.hasKidLock)
        assertTrue(available.hasChapters)
        assertTrue(available.hasWatchActions)
        assertTrue(available.hasScreenTargets)
        assertTrue(available.hasMore)
        assertTrue(available.hasLock)

        val singleTrack = controls.copy(
            quality = quality.copy(
                options = listOf(quality("720", 720)),
                audioTracks = listOf(AudioTrackTag("en", original = true), AudioTrackTag(null)),
            ),
        ).availability()
        assertFalse(singleTrack.hasQualityChoices)
        assertFalse(singleTrack.hasAudioTrackChoices)
    }

    @Test
    fun `toggling skip silence and other controls through surface controls reaches the same player actions`() {
        val harness = RecordingHarness()
        val controls = harness.surfaceControls()

        controls.toggles.onSetSkipSilence(true)
        controls.onSetSpeed(1.5f)
        controls.toggles.onSetVolumeBoost(VolumeBoost.AUTO)
        controls.toggles.onSetRepeatMode(RepeatMode.ONE)
        controls.onStartSleep(15.minutes)
        controls.onStopSleepAfterItem()
        controls.onCancelSleep()
        controls.settings.onSetSubtitleLanguage("en")
        controls.quality.onSelect("1080")
        controls.quality.onSelectAudioTrack("cy")
        controls.quality.onListen()
        controls.onSeekTo(SeekAsk(SeekSource.CHAPTER_LIST, 300_000L, "chapter tapped"))
        controls.toggles.onSetAutoPlayNext(false)
        controls.toggles.onSetSabrPlayback(true)
        controls.toggles.onKidLock?.invoke()
        controls.toggles.singer?.onSet?.invoke(false)
        controls.toggles.volumes?.onSet?.invoke(TrackVolumes(1f, 0.25f, 0f))
        controls.watchActions.onToggleLike()
        controls.onMore?.invoke()

        assertEquals(true, harness.controller.state.value?.skipSilence)
        assertEquals(1.5f, harness.controller.state.value?.speed)
        assertEquals(VolumeBoost.AUTO, harness.controller.state.value?.volumeBoost)
        assertEquals("en", harness.controller.state.value?.subtitleLanguage)
        assertEquals(listOf(RepeatMode.ONE), harness.repeated)
        assertEquals(listOf("start:15m", "after", "cancel"), harness.slept)
        assertEquals(listOf("1080"), harness.selectedQualities)
        assertEquals(listOf("cy"), harness.selectedTracks)
        assertEquals(listOf(300_000L), harness.seeks)
        assertEquals(
            listOf(
                "listen",
                "autoplay:false",
                "sabr:true",
                "kidlock",
                "singer:false",
                "volumes:0.25",
                "like",
                "more",
            ),
            harness.events,
        )
    }

    private fun volumes(onSet: (TrackVolumes?) -> Unit) =
        VolumesControl(TrackVolumes.AS_ON_THE_PAGE, false, SongPart.entries.toSet(), state = null, onSet = onSet)

    @Test
    fun `fast start counts only for a YouTube video that this phone plays`() {
        val file = RecordingHarness().surfaceControls()
        val video = file.copy(quality = file.quality.copy(streamsFromYouTube = true))
        val onATv = video.copy(state = video.state.copy(sending = Sending(to = Receiver("Plain TV"))))

        assertEquals(listOf(false, true, false), listOf(file, video, onATv).map { it.fastStartCounts })
    }

    private inner class RecordingHarness {
        val controller = FakePlaybackController()
        val repeated = mutableListOf<RepeatMode>()
        val slept = mutableListOf<String>()
        val selectedQualities = mutableListOf<String>()
        val selectedTracks = mutableListOf<String>()
        val seeks = mutableListOf<Long>()
        val events = mutableListOf<String>()

        fun surfaceControls(): PlayerSurfaceControls {
            val initial = sampleState()
            controller.emitState(initial)
            val actions = PhonePlayerActions(
                controller = controller,
                skip = { direction: SkipDirection -> events += "skip:$direction" },
                repeat = { repeated += it },
                sleep = PhoneSleep(
                    start = { slept += "start:$it" },
                    stopAfterItem = { slept += "after" },
                    cancel = { slept += "cancel" },
                ),
            )
            val quality = QualityControl(
                options = listOf(quality("1080", 1080), quality("720", 720)),
                selectedId = "720",
                onSelect = { selectedQualities += it },
                canListen = true,
                onListen = { events += "listen" },
                onWatch = { events += "watch" },
                audioTracks = listOf(AudioTrackTag("en", original = true), AudioTrackTag("cy", dubbed = true)),
                onSelectAudioTrack = { selectedTracks += it },
            )
            return PlayerSurfaceControls(
                state = initial,
                settings = VideoSettings(
                    quality = quality,
                    speed = initial.speed,
                    onSetSpeed = actions::setSpeed,
                    subtitles = listOf(SubtitleChoice("en", "English")),
                    onSetSubtitleLanguage = actions::setSubtitleLanguage,
                ),
                quality = quality,
                sleepTimer = mutableStateOf(SleepTimerState.Off),
                toggles = PlaybackToggles(
                    skipSilence = false,
                    onSetSkipSilence = actions::setSkipSilence,
                    autoPlayNext = true,
                    onSetAutoPlayNext = { events += "autoplay:$it" },
                    sabrPlayback = false,
                    onSetSabrPlayback = { events += "sabr:$it" },
                    onSetVolumeBoost = actions::setVolumeBoost,
                    repeatMode = RepeatMode.OFF,
                    onSetRepeatMode = actions::setRepeatMode,
                    onKidLock = { events += "kidlock" },
                    singer = SingerSwitch(true) { events += "singer:$it" },
                    volumes = volumes { events += "volumes:${it?.piano}" },
                ),
                watchActions = WatchActions.ReadOnly.copy(
                    canAct = true,
                    onToggleLike = { events += "like" },
                ),
                onStartSleep = actions::startSleep,
                onStopSleepAfterItem = actions::stopSleepAfterItem,
                onCancelSleep = actions::cancelSleep,
                onSetSpeed = actions::setSpeed,
                onSeekTo = { seeks += it.toMs },
                onMore = { events += "more" },
            )
        }
    }

    private fun sampleState(
        chapters: List<Chapter> = emptyList(),
        subtitles: List<SubtitleChoice> = emptyList(),
    ) = PlaybackState(
        itemId = MediaItemId("harbour-1"),
        title = "Harbour Lights",
        artist = "North Pier Radio",
        artworkUrl = null,
        kind = MediaKind.VIDEO,
        isPlaying = true,
        positionMs = 45_000,
        durationMs = 1_200_000,
        speed = 1f,
        hasVideo = true,
        chapters = chapters,
        subtitleChoices = subtitles,
    )

    private fun quality(id: String, height: Int) = VideoQuality(
        id = id,
        label = "${height}p",
        height = height,
        videoUrl = HttpUrl.of("https://example.test/video-$id.mp4"),
        audioUrl = null,
    )
}
