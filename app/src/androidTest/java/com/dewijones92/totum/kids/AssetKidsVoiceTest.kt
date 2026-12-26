package com.dewijones92.totum.kids

import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.support.PhoneInHand.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class AssetKidsVoiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val assets = instrumentation.targetContext.assets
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
    fun aSoundMadeInCodeComesFirstAndThenTheWord() {
        val egg = Clip(WordId("egg"), Language.WELSH)
        var saidAtOnce: Clip? = egg
        onMain {
            voice.say(listOf(egg), after = Noise.BELL)
            saidAtOnce = voice.saying.value
        }
        assertNull("the word did not wait for the bell", saidAtOnce)
        assertTrue("the word never came", eventually(ENDS_WITHIN_MS) { voice.saying.value == egg })
        assertTrue("it never came to an end", eventually(ENDS_WITHIN_MS) { voice.saying.value == null })
        assertEquals(emptyList<String>(), troubles)
    }

    @Test
    fun everyAnimalCallsAndThenItsWordComes() {
        Calls.all.forEach { call ->
            val word = Clip(call.animal, Language.ENGLISH)
            onMain { voice.say(listOf(word), after = call) }
            assertNull("the word did not wait for the ${call.animal.value}", voice.saying.value)
            assertTrue("the word never came", eventually(ENDS_WITHIN_MS) { voice.saying.value == word })
        }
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
            voice.say(clips)
            speaks = voice.saying.value == clips.first()
        }
        return speaks
    }

    private fun onMain(does: () -> Unit) = instrumentation.runOnMainSync(does)

    private fun lengthOf(clip: Clip): Long = MediaMetadataRetriever().use { reader ->
        assets.openFd(clip.asset).use { reader.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        checkNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
    }

    private companion object {
        const val ENDS_WITHIN_MS = 20_000L
    }
}
