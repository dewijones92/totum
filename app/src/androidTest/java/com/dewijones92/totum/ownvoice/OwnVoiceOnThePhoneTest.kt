package com.dewijones92.totum.ownvoice

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.util.Base64
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.diagnostics.AndroidBuildMemory
import com.dewijones92.totum.diagnostics.DiagnosticsStore
import com.dewijones92.totum.diagnostics.StateDumpSource
import com.dewijones92.totum.diagnostics.preferencesOf
import com.dewijones92.totum.kids.AndroidPhoneSound
import com.dewijones92.totum.kids.AssetKidsVoice
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Clips
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.OwnTake
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.PhoneInHand.eventually
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

class OwnVoiceOnThePhoneTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = (context as TotumApplication).container
    private val recordings = container.ownVoice.recordings
    private val voice = AssetKidsVoice(context, container.ownVoice)
    private val word = StandInMicrophone.aMadeUpWord()
    private val clip = Clip(WordId("ear"), Language.ENGLISH)
    private var another: Clip? = null

    @Before
    fun keepAMadeUpWord() {
        check(clip !in recordings.kept.value) { "somebody recorded this word; it is not replaced by a test" }
        assertFalse("the app has a sound for it", clip in Clips.all)
        keep(clip, word)
    }

    @After
    fun tidy() = onMain {
        voice.stop()
        listOfNotNull(clip, another).forEach(recordings::delete)
    }

    private fun onMain(does: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(does)

    private fun keep(clip: Clip, sound: ByteArray) = runBlocking(Dispatchers.Main) {
        assertTrue(recordings.tryOut(clip, sound) && recordings.keepTrial())
    }

    private fun says(clip: Clip): Boolean {
        var speaks = false
        onMain {
            voice.say(listOf(clip))
            speaks = voice.speaking.value
        }
        return speaks && eventually { !voice.speaking.value }
    }

    @Test
    fun itPlaysOnThisPhoneAndTotumsPlayerIsNotTouched() {
        val before = container.playbackController.state.value
        assertTrue("the recording did not play to its end", says(clip))
        assertEquals(before, container.playbackController.state.value)
    }

    @Test
    fun aRecordingThatCannotBePlayedLeavesTheWordToTheAppsVoice() {
        val broken = Clips.all.first { it !in recordings.kept.value }.also { another = it }
        keep(broken, "not a sound".toByteArray())
        assertTrue("nothing was said", says(broken))
    }

    @Test
    fun anotherAppsSpokenPromptEndsARecording() {
        val scope = MainScope()
        val folder = File(context.cacheDir, "own-voice-under-a-prompt")
        val sound = AndroidPhoneSound(context, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        val own = OwnVoice(
            OwnRecordings(folder),
            StandInMicrophone(),
            sound,
            container.kidLock.locked,
            MutableStateFlow(false),
            scope,
        )
        val audio = context.getSystemService(AudioManager::class.java)
        val prompt = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setOnAudioFocusChangeListener { }
            .build()
        try {
            onMain { own.record(clip) }
            val endsAlone = eventually(A_MOMENT_MS) { own.step.value != OwnVoiceStep.Recording(clip) }
            assertFalse("it ended by itself: ${own.step.value}", endsAlone)
            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(prompt))
            val end = OwnVoiceStep.Stopped(clip, WhyStopped.SOUND_TAKEN)
            assertTrue("it goes on: ${own.step.value}", eventually { own.step.value == end })
        } finally {
            audio.abandonAudioFocusRequest(prompt)
            onMain { own.leave() }
            scope.cancel()
            folder.deleteRecursively()
        }
    }

    @Test
    fun itIsKeptWhereAndroidMakesNoBackup() {
        val file = checkNotNull(recordings.soundOf(clip))
        assertTrue("${file.path} may be backed up", file.startsWith(context.noBackupFilesDir))
    }

    @Test
    fun noReportStateDumpOrBackupHasTheRecordingOrItsName() {
        says(clip)
        val waiting = DiagnosticsStore.pending(context).toSet()
        container.sendDiagnostics("written by OwnVoiceOnThePhoneTest")
        val report = DiagnosticsStore.pending(context).first { it !in waiting }.readText()
        val state = GZIPInputStream(runBlocking { stateDump() }.inputStream()).bufferedReader().use { it.readText() }
        val backup = runBlocking { container.backupService.create() }.toString()
        val left = mapOf("the report" to report, "the state dump" to state, "the backup" to backup)
        left.forEach { (what, text) ->
            assertTrue("$what is empty", text.length > SOME_TEXT)
            namesAndBytes().forEach { assertFalse("$what has the recording: $it", it in text) }
        }
        val count = JSONObject(report).getJSONObject("state").getString("kidsCorner.ownRecordings")
        assertEquals(recordings.kept.value.size.toString(), count)
    }

    private suspend fun stateDump(): ByteArray = StateDumpSource(
        inputs = { reading -> checkNotNull(container.askStateSource).inputs(reading) },
        preferences = { preferencesOf(context) },
        installId = { "test" },
        memory = AndroidBuildMemory(context),
    ).gzipped()

    private fun namesAndBytes(): List<String> {
        val file = checkNotNull(recordings.soundOf(clip))
        val middle = word.size / 2
        val bytes = List(3) { Base64.encodeToString(word, middle + it, A_FEW_BYTES, Base64.NO_WRAP) }
        val plain = String(word, middle, A_FEW_BYTES, Charsets.ISO_8859_1)
        return bytes + plain + file.name + checkNotNull(file.parentFile).name
    }

    @Test
    fun theRealMicrophoneOpensAndIsLetGo() {
        grantTheMicrophoneForGoodWhichNoOtherTestMinds()
        PhoneInHand.wake()
        val microphone = PhoneMicrophone(context)
        assertTrue("the test may not use the microphone", microphone.allowed)
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(2) { time ->
                var asked = 0
                val heard = runBlocking { microphone.listen { ++asked > A_FEW_READS } }
                assertTrue("time $time: $heard", heard is Heard.Sound && heard.samples.size > OwnTake.RATE / 10)
            }
        }
    }

    private fun grantTheMicrophoneForGoodWhichNoOtherTestMinds() {
        PhoneInHand.shell("pm grant ${context.packageName} android.permission.RECORD_AUDIO")
    }

    private companion object {
        const val A_MOMENT_MS = 500L
        const val SOME_TEXT = 50
        const val A_FEW_BYTES = 48
        const val A_FEW_READS = 10
    }
}
