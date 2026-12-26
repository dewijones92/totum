package com.dewijones92.totum.ownvoice

import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.OwnTake
import com.dewijones92.totum.kids.PhoneSound
import com.dewijones92.totum.kids.SoundChange
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Idle
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Recording
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Stopped
import com.dewijones92.totum.ownvoice.OwnVoiceStep.Waiting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class OwnVoiceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val dog = Clip(WordId("dog"), Language.WELSH)
    private val ear = Clip(WordId("ear"), Language.ENGLISH)
    private val locked = MutableStateFlow(false)
    private val alarm = MutableStateFlow(false)
    private val folder get() = File(temp.root, "own-voice")
    private val files get() = folder.list().orEmpty().sorted()
    private var quietened = 0

    private val microphone = object : Microphone {
        var opened = 0
        var closed = 0
        var closesInMs = 0L
        val soundAtItsEnd = mutableListOf<Boolean>()
        var gives: Heard = Heard.Sound(aTone(500))
        override var allowed = true

        override suspend fun listen(enough: () -> Boolean): Heard {
            opened++
            try {
                while (!enough()) delay(1)
                return gives
            } finally {
                soundAtItsEnd += sound.held
                withContext(NonCancellable) { delay(closesInMs) }
                closed++
            }
        }
    }

    private val sound = object : PhoneSound {
        var gives = true
        var held = false
        lateinit var changed: (SoundChange) -> Unit

        override fun ask(changed: (SoundChange) -> Unit): Boolean {
            this.changed = changed
            held = gives
            return gives
        }

        override fun giveBack() {
            held = false
        }
    }

    private fun aTone(ms: Int, hz: Int = 440): ShortArray {
        val quiet = OwnTake.RATE / 2
        val sounds = OwnTake.RATE / 1_000 * ms
        return ShortArray(quiet + sounds + quiet) {
            val loud = if (it in quiet until quiet + sounds) 6_000 else 0
            (loud * sin(2 * PI * hz * it / OwnTake.RATE)).toInt().toShort()
        }
    }

    private fun recorder(does: suspend OwnVoice.() -> Unit) = runBlocking {
        val scope: CoroutineScope = this + Job()
        val voice = OwnVoice(OwnRecordings(folder), microphone, sound, locked, alarm, scope) { quietened++ }
        try {
            withTimeout(WITHIN_MS) { voice.does() }
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    private suspend fun OwnVoice.startsOn(clip: Clip) {
        val before = microphone.opened
        record(clip)
        assertEquals(Recording(clip), step.value)
        while (microphone.opened == before) delay(1)
    }

    private suspend fun OwnVoice.ends(): OwnVoiceStep = step.first { it !is Recording }

    private suspend fun OwnVoice.records(clip: Clip) {
        startsOn(clip)
        finish()
        assertEquals(Waiting(clip), ends())
    }

    private suspend fun OwnVoice.records(clip: Clip, tone: ShortArray): ByteArray {
        microphone.gives = Heard.Sound(tone)
        records(clip)
        return checkNotNull(soundOf(clip)).readBytes()
    }

    @Test
    fun `nothing is kept before it is said to be kept`() = recorder {
        records(ear)
        assertEquals(emptySet<Clip>(), kept.value)
        assertTrue("it can be heard first", checkNotNull(soundOf(ear)).length() > 0)
        keep()
        assertEquals(Idle, step.value)
        assertEquals(setOf(ear), kept.value)
        assertEquals(listOf("en-ear.wav"), files)
        assertEquals("another start of the app finds it", setOf(ear), OwnRecordings(folder).kept.value)
        assertEquals(1, quietened)
        assertFalse("the phone's sound is given back", sound.held)
        assertEquals(1, microphone.closed)
    }

    @Test
    fun `an old recording stays until the new one is kept`() = recorder {
        val first = records(dog, aTone(400))
        keep()
        val second = records(dog, aTone(700, hz = 300))
        assertFalse("both are the same", first.contentEquals(second))
        drop()
        assertArrayEquals(first, checkNotNull(soundOf(dog)).readBytes())
        records(dog, aTone(700, hz = 300))
        keep()
        assertArrayEquals(second, checkNotNull(soundOf(dog)).readBytes())
        assertEquals(listOf("cy-dog.wav"), files)
    }

    @Test
    fun `deleting one leaves the others, and deleting all leaves nothing`() = recorder {
        listOf(dog, ear).forEach {
            records(it)
            keep()
        }
        delete(dog)
        assertNull(soundOf(dog))
        assertEquals(setOf(ear), kept.value)
        records(dog)
        deleteAll()
        assertEquals(Idle, step.value)
        assertEquals(emptySet<Clip>(), kept.value)
        assertEquals(emptyList<String>(), files)
    }

    @Test
    fun `a recording of a word that was there before is kept, never played for the new word, and can be deleted`() {
        val bus = Clip(WordId("bus"), Language.MANDARIN)
        folder.mkdirs()
        File(folder, "zh-bus.wav").writeBytes(OwnTake.asWav(aTone(400)))
        recorder {
            assertEquals(emptySet<Clip>(), kept.value)
            assertNull(soundOf(bus))
            assertEquals(mapOf(bus to "公共汽車"), earlier.value)
            records(bus)
            keep()
            assertEquals(setOf(bus), kept.value)
            assertEquals(listOf("zh-bus-2.wav", "zh-bus.wav"), files)
            deleteAll()
            assertEquals(emptyMap<Clip, String>(), earlier.value)
            assertEquals(emptyList<String>(), files)
        }
    }

    @Test
    fun `what ends a recording is said, and nothing is kept`() = recorder {
        val ends = listOf<Pair<WhyStopped, () -> Unit>>(
            WhyStopped.ALARM to { alarm.value = true },
            WhyStopped.LOCKED to { locked.value = true },
            WhyStopped.SOUND_TAKEN to { sound.changed(SoundChange.LOST_FOR_A_WHILE) },
            WhyStopped.SOUND_TAKEN to { sound.changed(SoundChange.SPOKEN_OVER) },
            WhyStopped.LEFT to { outOfSight() },
        )
        ends.forEach { (why, happens) ->
            startsOn(dog)
            happens()
            assertEquals(Stopped(dog, why), ends())
            while (microphone.closed < microphone.opened || sound.held) delay(1)
            assertEquals(emptyList<String>(), files)
            alarm.value = false
            locked.value = false
        }
        assertEquals(emptySet<Clip>(), kept.value)
    }

    @Test
    fun `a recording that gives no word is not offered`() = recorder {
        val poor = mapOf(
            WhyStopped.NOTHING_HEARD to Heard.Sound(ShortArray(OwnTake.RATE)),
            WhyStopped.SOUND_TAKEN to Heard.TakenAway,
            WhyStopped.NO_MICROPHONE to Heard.NotThere,
        )
        poor.forEach { (why, heard) ->
            microphone.gives = heard
            startsOn(dog)
            finish()
            assertEquals(Stopped(dog, why), ends())
        }
        assertEquals(emptyList<String>(), files)
    }

    @Test
    fun `while it is locked for a child nothing is recorded, heard, kept or deleted`() = recorder {
        records(ear)
        keep()
        val keptSound = checkNotNull(soundOf(ear)).readBytes()
        records(ear, aTone(800, hz = 200))
        locked.value = true
        assertArrayEquals("the games hear the kept one", keptSound, checkNotNull(soundOf(ear)).readBytes())
        keep()
        delete(ear)
        deleteAll()
        assertEquals(setOf(ear), kept.value)
        val opened = microphone.opened
        record(dog)
        assertEquals(Stopped(dog, WhyStopped.LOCKED), step.value)
        assertEquals(opened, microphone.opened)
        locked.value = false
        assertArrayEquals(keptSound, checkNotNull(OwnRecordings(folder).soundOf(ear)).readBytes())
    }

    @Test
    fun `without the microphone or the phone's sound nothing starts`() = recorder {
        microphone.allowed = false
        record(dog)
        assertEquals(Stopped(dog, WhyStopped.NOT_ALLOWED), step.value)
        microphone.allowed = true
        sound.gives = false
        record(dog)
        assertEquals(Stopped(dog, WhyStopped.SOUND_TAKEN), ends())
        assertEquals(0, microphone.opened)
        assertEquals(0, quietened)
    }

    @Test
    fun `a recording that waits is not lost by starting another`() = recorder {
        records(dog)
        record(ear)
        assertEquals(Waiting(dog, alsoAskedFor = ear), step.value)
        keep()
        assertEquals(setOf(dog), kept.value)
    }

    @Test
    fun `a file left behind by a crash goes when the page opens, and a kept one stays`() = recorder {
        records(dog)
        keep()
        File(folder, "trial.part").writeBytes(ByteArray(10))
        leave()
        assertEquals(listOf("cy-dog.wav"), files)
    }

    @Test
    fun `leaving the page drops what was not kept`() = recorder {
        records(dog)
        leave()
        assertNull(soundOf(dog))
        startsOn(dog)
        leave()
        while (microphone.closed < microphone.opened) delay(1)
        assertEquals(Idle, step.value)
        assertEquals(emptyList<String>(), files)
    }

    @Test
    fun `a recording begun while the one before still closes has the sound to its end and is offered`() = recorder {
        microphone.closesInMs = 200
        startsOn(dog)
        leave()
        record(dog)
        delay(20)
        leave()
        record(ear)
        assertEquals(Recording(ear), step.value)
        while (microphone.opened < 2) delay(1)
        assertEquals("the one before is closed first", 1, microphone.closed)
        delay(300)
        assertEquals("nothing of the one before ends it", Recording(ear), step.value)
        finish()
        assertEquals(Waiting(ear), ends())
        assertTrue("the sound was given back too early", microphone.soundAtItsEnd.last())
        assertFalse(sound.held)
        keep()
        assertEquals(setOf(ear), kept.value)
        assertEquals(listOf("en-ear.wav"), files)
    }

    @Test
    fun `pressing again before the microphone has opened still ends the recording`() = recorder {
        microphone.closesInMs = 100
        startsOn(dog)
        outOfSight()
        record(ear)
        finish()
        assertEquals(Waiting(ear), ends())
    }

    @Test
    fun `a phone with no room says so`() = recorder {
        folder.writeText("a file where the folder should be")
        startsOn(dog)
        finish()
        assertEquals(Stopped(dog, WhyStopped.NOT_SAVED), ends())
    }

    private companion object {
        const val WITHIN_MS = 30_000L
    }
}
