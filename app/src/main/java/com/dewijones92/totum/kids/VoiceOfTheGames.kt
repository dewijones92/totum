package com.dewijones92.totum.kids

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

enum class SoundChange { OURS_AGAIN, SPOKEN_OVER, LOST_FOR_A_WHILE, LOST }

interface PhoneSound {
    fun ask(changed: (SoundChange) -> Unit): Boolean
    fun giveBack()
}

object NobodyElseSounds : PhoneSound {
    override fun ask(changed: (SoundChange) -> Unit): Boolean = true
    override fun giveBack() = Unit
}

class VoiceOfTheGames(
    private val voice: KidsVoice,
    private val phone: PhoneSound,
    private val alarmRings: () -> Boolean,
    private val alarms: Flow<Boolean> = emptyFlow(),
    private val music: KidsMusic = NoKidsMusic,
) : KidsVoice {
    private enum class Sound { NOT_ASKED, OURS, WAITING }

    private var sound = Sound.NOT_ASKED
    private var tune: Tune? = null
    private var there = true
    override val saying: StateFlow<Clip?> = voice.saying
    override val sounding: StateFlow<Boolean> = voice.sounding

    fun open() {
        there = true
        maySpeak()
    }

    fun close() {
        voice.stop()
        plays(null)
        phone.giveBack()
        sound = Sound.NOT_ASKED
    }

    fun leaves() {
        there = false
        Diag.log(KidsCorner.TAG, "the games are not on the screen; nothing sounds")
        voice.stop()
        music.stop()
    }

    fun returns() {
        there = true
        tune?.let(::plays)
    }

    fun plays(next: Tune?) {
        tune = next
        when {
            next == null -> music.stop()
            maySpeak() -> music.play(next)
        }
    }

    suspend fun keepsMusicUnder() = saying.map { it != null }.distinctUntilChanged().collect(music::under)

    suspend fun hushForAlarms() = alarms.collect { rings ->
        if (rings) {
            Diag.log(KidsCorner.TAG, "an alarm begins; the games stop speaking")
            voice.stop()
            music.stop()
        } else {
            tune?.let(::plays)
        }
    }

    override fun say(clips: List<Clip>, after: ShortArray?) {
        if (maySpeak()) voice.say(clips, after)
    }

    override fun squeak(sound: ShortArray) {
        if (maySpeak()) voice.squeak(sound)
    }

    override fun stop() = voice.stop()

    private fun maySpeak(): Boolean = when {
        !there -> quiet("they are not on the screen")
        alarmRings() -> quiet("an alarm rings")
        sound == Sound.OURS -> true
        sound == Sound.WAITING -> quiet("something else sounds for a while")
        phone.ask(::changed) -> {
            Diag.log(KidsCorner.TAG, "the phone's sound is the games' now; other apps pause")
            sound = Sound.OURS
            true
        }
        else -> quiet("Android did not give the games the sound")
    }

    private fun quiet(why: String): Boolean {
        Diag.log(KidsCorner.TAG, "the games keep quiet: $why")
        return false
    }

    private fun changed(change: SoundChange) {
        Diag.log(KidsCorner.TAG, "the phone's sound: ${change.name.lowercase()}")
        sound = when (change) {
            SoundChange.OURS_AGAIN -> Sound.OURS
            SoundChange.LOST_FOR_A_WHILE -> Sound.WAITING
            SoundChange.LOST -> Sound.NOT_ASKED
            SoundChange.SPOKEN_OVER -> sound
        }
        if (sound == Sound.OURS) {
            tune?.let(::plays)
        } else {
            voice.stop()
            music.stop()
        }
    }
}
