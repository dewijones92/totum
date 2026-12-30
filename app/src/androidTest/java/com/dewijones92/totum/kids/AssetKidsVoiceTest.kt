package com.dewijones92.totum.kids

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.support.PhoneInHand.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class AssetKidsVoiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val voice = AssetKidsVoice(instrumentation.targetContext)
    private val troubles = CopyOnWriteArrayList<String>()
    private lateinit var before: Diag.Sink

    @Before
    fun listenForTrouble() {
        before = Diag.sink
        Diag.sink = Diag.Sink { level, tag, message, error ->
            before.write(level, tag, message, error)
            if (tag == KidsCorner.TAG && level == Diag.Level.WARN) troubles += message
        }
    }

    @After
    fun quiet() {
        onMain { voice.stop() }
        Diag.sink = before
    }

    @Test
    fun aWordAndThenTheOneAskedForAreBothPlayedToTheEnd() {
        val two = listOf("dog", "train").map { Clip(WordId(it), Language.WELSH) }
        val began = SystemClock.elapsedRealtime()
        assertTrue("nothing plays", startsToSay(two))
        assertTrue("it never came to an end", eventually(ENDS_WITHIN_MS) { voice.saying.value == null })
        val took = SystemClock.elapsedRealtime() - began
        val longest = two.maxOf(::lengthOf)
        assertTrue("both together took ${took}ms, and one alone is ${longest}ms", took > longest)
        assertEquals(emptyList<String>(), troubles)
    }

    @Test
    fun aWordThatIsBeingSaidIsNotCutOffByTheNextOne() {
        val (dog, train) = listOf("dog", "train").map { Clip(WordId(it), Language.WELSH) }
        val began = SystemClock.elapsedRealtime()
        assertTrue("nothing plays", startsToSay(listOf(dog)))
        onMain { voice.say(listOf(train)) }
        assertEquals("the first word is gone", dog, voice.saying.value)
        assertTrue("the second word never came", eventually(ENDS_WITHIN_MS) { voice.saying.value == train })
        val took = SystemClock.elapsedRealtime() - began
        assertTrue("the first word had only ${took}ms of its ${lengthOf(dog)}ms", took > lengthOf(dog) * 9 / 10)
        assertEquals(emptyList<String>(), troubles)
    }

    @Test
    fun aSoundMadeInCodeComesFirstAndThenTheWord() {
        val egg = Clip(WordId("egg"), Language.WELSH)
        var saidAtOnce: Clip? = egg
        var soundsAtOnce = false
        onMain {
            voice.say(listOf(egg), after = Noise.BELL.sound)
            saidAtOnce = voice.saying.value
            soundsAtOnce = voice.sounding.value
        }
        assertNull("the word did not wait for the bell", saidAtOnce)
        assertTrue("the bell counts as silence", soundsAtOnce)
        assertTrue("the word never came", eventually(ENDS_WITHIN_MS) { voice.saying.value == egg })
        assertTrue("it never came to an end", eventually(ENDS_WITHIN_MS) { !voice.sounding.value })
        assertNull(voice.saying.value)
        assertEquals(emptyList<String>(), troubles)
    }

    @Test
    fun aSoundAloneIsNotOverBeforeItsEnd() {
        val call = Instrument.PIANO.song(listOf(0, 1, 0))
        val began = SystemClock.elapsedRealtime()
        onMain { voice.say(emptyList(), after = call) }
        assertTrue("nothing sounds", voice.sounding.value)
        assertTrue("it never came to an end", eventually(ENDS_WITHIN_MS) { !voice.sounding.value })
        val took = SystemClock.elapsedRealtime() - began
        val lasts = call.size * 1_000L / OwnTake.RATE
        assertTrue("silence after ${took}ms, and the sound lasts ${lasts}ms", took > lasts * 9 / 10)
        onMain { voice.squeak(Noise.TOOT.sound) }
        assertTrue("a squeak counts as silence", voice.sounding.value)
        onMain { voice.stop() }
        assertFalse("it sounds on after it was stopped", voice.sounding.value)
        assertEquals(emptyList<String>(), troubles)
    }

    @Test
    fun everyClipStartsOnAPhone() {
        val silent = Clips.all.filterNot { startsToSay(listOf(it)) }
        assertEquals(emptyList<Clip>(), silent)
        assertEquals(emptyList<String>(), troubles)
        onMain { voice.stop() }
        assertNull(voice.saying.value)
    }

    private fun startsToSay(clips: List<Clip>): Boolean {
        var speaks = false
        onMain {
            voice.stop()
            voice.say(clips)
            speaks = voice.saying.value == clips.first()
        }
        return speaks
    }

    private fun onMain(does: () -> Unit) = instrumentation.runOnMainSync(does)

    private companion object {
        const val ENDS_WITHIN_MS = 20_000L
    }
}
