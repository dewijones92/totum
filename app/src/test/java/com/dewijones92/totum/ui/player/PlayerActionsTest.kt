package com.dewijones92.totum.ui.player

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.CaptionsAsk
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.targets.TargetDeck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class PlayerActionsTest {

    private class RecordingDeck : TargetDeck {
        val controls = mutableListOf<Pair<String, TargetControl>>()
        val sleeps = mutableListOf<String>()

        override fun act(id: String, control: TargetControl) {
            controls += id to control
        }

        override fun startSleep(id: String, duration: Duration, switchOff: Boolean) {
            sleeps += "start $id $duration switchOff=$switchOff"
        }

        override fun sleepAfterItems(id: String, itemIds: List<String>, title: String?, switchOff: Boolean) {
            sleeps += "after $id $itemIds switchOff=$switchOff"
        }

        override fun cancelSleep(id: String) {
            sleeps += "cancel $id"
        }

        override fun changeSleepSwitchOff(id: String, update: SwitchOffTick.UpdateTimer) {
            sleeps += "switch off $id switchOff=${update.ask.switchOff}"
        }

        override fun switchOffNotChanged(id: String, refusal: SwitchOffTick.CannotNameItems) {
            sleeps += "switch off not changed $id"
        }
    }

    private val song = BackupItem(
        "song-1",
        "feed",
        "A song",
        mediaUrl = "https://example.com/a.mp3",
        contentKind = "STANDARD",
        playbackType = "AUDIO",
        durationMs = 200_000,
    )

    private fun deckState(playing: Boolean = true, positionMs: Long = 100_000, sound: SoundSettings = SoundSettings()) =
        TargetState(
            Target("lg", "LG TV", TargetKind.TV),
            listOf(TargetEntry(song)),
            at = 0,
            playing = playing,
            positionMs = positionMs,
            durationMs = 200_000,
            sound = sound,
        )

    private val deck = RecordingDeck()
    private var targetState = deckState()
    private val target = TargetPlayerActions("lg", { targetState }, deck)

    private val controller = FakePlaybackController()
    private val skipped = mutableListOf<SkipDirection>()
    private val repeated = mutableListOf<RepeatMode>()
    private val slept = mutableListOf<String>()
    private val phone = PhonePlayerActions(
        controller = controller,
        skip = { skipped += it },
        repeat = { repeated += it },
        sleep = PhoneSleep({ slept += "start $it" }, { slept += "after" }, { slept += "cancel" }),
    )

    private fun phonePlaying(isPlaying: Boolean = true) = PlaybackState(
        itemId = MediaItemId("song-1"),
        title = "A song",
        artist = null,
        artworkUrl = null,
        speed = 1f,
        isPlaying = isPlaying,
        wantsToPlay = isPlaying,
        positionMs = 100_000,
        durationMs = 200_000,
    )

    private fun sent(): List<TargetControl> = deck.controls.map { it.second }

    @Test
    fun `play and pause go to the target as PLAY or PAUSE by what the deck is doing now`() {
        target.togglePlayPause()
        targetState = deckState(playing = false)
        target.togglePlayPause()

        assertEquals(listOf(TargetAction.PAUSE, TargetAction.PLAY), sent().map { it.action })
        assertEquals(listOf("lg", "lg"), deck.controls.map { it.first })
    }

    @Test
    fun `play and pause go to the phone's controller when the destination is the phone`() {
        controller.emitState(phonePlaying())

        phone.togglePlayPause()

        assertEquals(false, controller.state.value?.wantsToPlay)
    }

    @Test
    fun `explicit setPlaying does not flip an already playing item to paused`() {
        controller.emitState(phonePlaying(isPlaying = true))

        phone.setPlaying(true)
        assertEquals(true, controller.state.value?.wantsToPlay)

        phone.setPlaying(false)
        assertEquals(false, controller.state.value?.wantsToPlay)

        targetState = deckState(playing = true)
        target.setPlaying(true)
        target.setPlaying(false)
        assertEquals(listOf(TargetAction.PLAY, TargetAction.PAUSE), sent().map { it.action })
    }

    @Test
    fun `the seek steps are the shared ones on both destinations`() {
        controller.emitState(phonePlaying())

        phone.seekBackward()
        phone.seekForward()
        target.seekBackward()
        target.seekForward()

        assertEquals(100_000 - SeekSteps.BACK_MS + SeekSteps.FORWARD_MS, controller.state.value?.positionMs)
        assertEquals(
            listOf(100_000 - SeekSteps.BACK_MS, 100_000 + SeekSteps.FORWARD_MS),
            sent().map { it.positionMs },
        )
    }

    @Test
    fun `a seek on the target stays inside the item`() {
        targetState = deckState(positionMs = 195_000)
        target.seekForward()
        targetState = deckState(positionMs = 4_000)
        target.seekBackward()

        assertEquals(listOf(200_000L, 0L), sent().map { it.positionMs })
    }

    @Test
    fun `seeking to a place sends that place`() {
        target.seekTo(42_000)

        assertEquals(TargetControl(TargetAction.SEEK, positionMs = 42_000), sent().single())
    }

    @Test
    fun `previous and next are the queue's skip on the phone and PREVIOUS and NEXT on the target`() {
        phone.skipPrevious()
        phone.skipNext()
        target.skipPrevious()
        target.skipNext()

        assertEquals(listOf(SkipDirection.PREVIOUS, SkipDirection.NEXT), skipped)
        assertEquals(listOf(TargetAction.PREVIOUS, TargetAction.NEXT), sent().map { it.action })
    }

    @Test
    fun `captions go to the target as a CAPTIONS ask and to the phone's controller`() {
        controller.emitState(phonePlaying())

        phone.setSubtitleLanguage("en")
        target.setSubtitleLanguage("en")
        target.setSubtitleLanguage(null)

        assertEquals("en", controller.state.value?.subtitleLanguage)
        assertEquals(
            listOf(CaptionsAsk(on = true, language = "en"), CaptionsAsk(on = false, language = null)),
            sent().map { it.captions },
        )
    }

    @Test
    fun `skip silence and boost keep the other half of the target's sound settings`() {
        targetState = deckState(sound = SoundSettings(skipSilence = false, boost = VolumeBoost.AUTO))
        target.setSkipSilence(true)
        targetState = deckState(sound = SoundSettings(skipSilence = true, boost = VolumeBoost.OFF))
        target.setVolumeBoost(VolumeBoost.AUTO)

        assertEquals(
            listOf(
                SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO),
                SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO),
            ),
            sent().map { it.sound },
        )
        assertEquals(listOf(TargetAction.SOUND, TargetAction.SOUND), sent().map { it.action })
    }

    @Test
    fun `setAudioOnly on a target keeps skip silence and boost`() {
        targetState = deckState(sound = SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO, audioOnly = false))
        target.setAudioOnly(true)
        targetState = deckState(sound = SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO, audioOnly = true))
        target.setAudioOnly(false)

        assertEquals(
            listOf(
                SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO, audioOnly = true),
                SoundSettings(skipSilence = true, boost = VolumeBoost.AUTO, audioOnly = false),
            ),
            sent().map { it.sound },
        )
        assertEquals(listOf(TargetAction.SOUND, TargetAction.SOUND), sent().map { it.action })
    }

    @Test
    fun `skip silence and boost go to the phone's controller on the phone`() {
        controller.emitState(phonePlaying())

        phone.setSkipSilence(true)
        phone.setVolumeBoost(VolumeBoost.AUTO)

        assertEquals(true, controller.state.value?.skipSilence)
        assertEquals(VolumeBoost.AUTO, controller.state.value?.volumeBoost)
    }

    @Test
    fun `repeat goes to the target as REPEAT and to the phone's setting on the phone`() {
        phone.setRepeatMode(RepeatMode.ONE)
        target.setRepeatMode(RepeatMode.ONE)

        assertEquals(listOf(RepeatMode.ONE), repeated)
        assertEquals(TargetControl(TargetAction.REPEAT, repeat = RepeatMode.ONE), sent().single())
    }

    @Test
    fun `speed is a phone control and a target sends nothing for it`() {
        controller.emitState(phonePlaying())

        phone.setSpeed(1.5f)
        target.setSpeed(1.5f)

        assertEquals(1.5f, controller.state.value?.speed)
        assertTrue(deck.controls.isEmpty())
    }

    @Test
    fun `sleep timers start, end after the item and cancel on the right deck`() {
        val withSwitchOff = TargetPlayerActions("lg", { targetState }, deck, switchOffWhenSleepEnds = true)

        phone.startSleep(5.minutes)
        phone.stopSleepAfterItem()
        phone.cancelSleep()
        withSwitchOff.startSleep(5.minutes)
        withSwitchOff.stopSleepAfterItem()
        withSwitchOff.cancelSleep()

        assertEquals(listOf("start 5m", "after", "cancel"), slept)
        assertEquals(
            listOf(
                "start lg 5m switchOff=true",
                "after lg [song-1] switchOff=true",
                "cancel lg",
            ),
            deck.sleeps,
        )
    }
}
