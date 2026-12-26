package com.dewijones92.totum.ownvoice

import android.content.Context
import android.media.AudioManager
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.kids.AndroidPhoneSound
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.OwnSounds
import com.dewijones92.totum.kids.OwnTake
import com.dewijones92.totum.kids.PhoneSound
import com.dewijones92.totum.kids.SoundChange
import com.dewijones92.totum.kids.quietenThisPhone
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Idle
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Recording
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Stopped
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Waiting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class OwnVoice(
    internal val recordings: OwnRecordings,
    private val microphone: Microphone,
    private val phoneSound: PhoneSound,
    private val locked: StateFlow<Boolean>,
    private val alarmRings: Flow<Boolean>,
    private val scope: CoroutineScope,
    private val quieten: () -> Unit = {},
) : OwnSounds {
    private val now = MutableStateFlow<OwnVoiceStep>(Idle)
    val step: StateFlow<OwnVoiceStep> = now.asStateFlow()
    private var running: Job? = null
    private var enough = AtomicBoolean()
    private val oneAtATime = Mutex()

    val mayListen: Boolean get() = microphone.allowed
    override val kept: StateFlow<Set<Clip>> = recordings.kept
    val earlier: StateFlow<Map<Clip, String>> = recordings.earlier

    override fun soundOf(clip: Clip): File? =
        recordings.trial(clip)?.takeUnless { locked.value } ?: recordings.soundOf(clip)

    fun record(clip: Clip) {
        val before = now.value
        when {
            locked.value -> refuse(clip, WhyStopped.LOCKED)
            before is Recording -> Diag.log(TAG, "one recording at a time")
            before is Waiting && before.clip != clip -> now.value = before.copy(alsoAskedFor = clip)
            !mayListen -> refuse(clip, WhyStopped.NOT_ALLOWED)
            else -> begin(clip)
        }
    }

    fun finish() {
        enough.set(true)
    }

    fun outOfSight() {
        val recording = now.value as? Recording ?: return
        running?.cancel()
        now.value = Stopped(recording.clip, WhyStopped.LEFT).also(::told)
    }

    fun leave() {
        running?.cancel()
        recordings.dropTrial()
        now.value = Idle
    }

    fun keep() = unlessLocked {
        val waiting = now.value as? Waiting ?: return@unlessLocked
        now.value = if (recordings.keepTrial()) Idle else Stopped(waiting.clip, WhyStopped.NOT_SAVED).also(::told)
    }

    fun drop() = unlessLocked(::leave)

    fun delete(clip: Clip) = unlessLocked { recordings.delete(clip) }

    fun deleteAll() = unlessLocked {
        leave()
        recordings.deleteAll()
    }

    private fun unlessLocked(does: () -> Unit) {
        if (locked.value) Diag.log(TAG, "locked for a child; the recordings stay as they are") else does()
    }

    private fun refuse(clip: Clip, why: WhyStopped) {
        recordings.dropTrial()
        now.value = Stopped(clip, why).also(::told)
    }

    private fun begin(clip: Clip) {
        val pressedAgain = AtomicBoolean()
        enough = pressedAgain
        recordings.dropTrial()
        now.value = Recording(clip)
        running = scope.launch {
            oneAtATime.withLock {
                try {
                    val end = endOf(clip, pressedAgain::get)
                    ensureActive()
                    now.value = end.also(::told)
                } finally {
                    if (now.value !is Waiting) recordings.dropTrial()
                }
            }
        }
    }

    private suspend fun endOf(clip: Clip, enough: () -> Boolean): OwnVoiceStep {
        val taken = Channel<Unit>(Channel.CONFLATED)
        val ours = phoneSound.ask { change -> if (change != SoundChange.OURS_AGAIN) taken.trySend(Unit) }
        if (!ours) return Stopped(clip, WhyStopped.SOUND_TAKEN)
        return try {
            quieten()
            merge<OwnVoiceStep>(
                locked.filter { it }.map { Stopped(clip, WhyStopped.LOCKED) },
                alarmRings.filter { it }.map { Stopped(clip, WhyStopped.ALARM) },
                taken.receiveAsFlow().map { Stopped(clip, WhyStopped.SOUND_TAKEN) },
                flow { emit(listenFor(clip, enough)) },
            ).first()
        } finally {
            phoneSound.giveBack()
        }
    }

    private suspend fun listenFor(
        clip: Clip,
        enough: () -> Boolean,
    ): OwnVoiceStep = when (val heard = microphone.listen(enough)) {
        Heard.NotThere -> Stopped(clip, WhyStopped.NO_MICROPHONE)
        Heard.TakenAway -> Stopped(clip, WhyStopped.SOUND_TAKEN)
        is Heard.Sound -> {
            val tidy = withContext(Dispatchers.Default) { OwnTake.tidied(heard.samples) }
            Diag.log(TAG, "heard ${ms(heard.samples)} ms, of which ${tidy?.let(::ms) ?: 0} ms are a word")
            when {
                tidy == null -> Stopped(clip, WhyStopped.NOTHING_HEARD)
                recordings.tryOut(clip, OwnTake.asWav(tidy)) -> Waiting(clip)
                else -> Stopped(clip, WhyStopped.NOT_SAVED)
            }
        }
    }

    companion object {
        const val TAG = "ownvoice"
    }
}

private fun ms(samples: ShortArray) = samples.size / (OwnTake.RATE / MS)

private fun told(end: OwnVoiceStep) = when (end) {
    is Stopped -> Diag.log(OwnVoice.TAG, "nothing new was recorded: ${end.why.name.lowercase()}")
    is Waiting -> Diag.log(OwnVoice.TAG, "recorded; not kept yet")
    else -> Unit
}

private const val MS = 1_000

internal fun ownVoiceFor(c: AppContainer, context: Context): OwnVoice = OwnVoice(
    recordings = OwnRecordings(File(context.noBackupFilesDir, "own-voice")),
    microphone = PhoneMicrophone(context),
    phoneSound = AndroidPhoneSound(context, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE),
    locked = c.kidLock.locked,
    alarmRings = c.dailyAlarms.view.map { it.ringing },
    scope = c.applicationScope + Dispatchers.Main.immediate,
    quieten = {
        c.kidsCorner.voice.stop()
        quietenThisPhone(c)
    },
)
