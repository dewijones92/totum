package com.dewijones92.totum

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.playback.SharedPrefsPlaybackSpeedStore
import com.dewijones92.totum.playback.SharedPrefsVolumeBoostStore
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.withPlayerChoices
import com.dewijones92.totum.recorder.RecorderChoiceStore
import com.dewijones92.totum.recorder.RecorderChoices
import com.dewijones92.totum.workapps.SnoozedKeys
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatchAStoresTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var choicesBefore: RecorderChoices
    private var speedBefore = 1f

    @Before
    fun remember() {
        choicesBefore = RecorderChoiceStore(context).read()
        speedBefore = runBlocking { SharedPrefsPlaybackSpeedStore(context).speed() }
    }

    @After
    fun restore() {
        RecorderChoiceStore(context).write(choicesBefore)
        runBlocking { SharedPrefsPlaybackSpeedStore(context).save(speedBefore) }
    }

    @Test
    fun theRecorderRemembersWhatYouSwitchedOffAndStartsWithEverythingOn() {
        val store = RecorderChoiceStore(context)

        store.write(RecorderChoices(mic = false, face = true, taps = false))

        assertEquals(RecorderChoices(mic = false, face = true, taps = false), RecorderChoiceStore(context).read())
        assertEquals(RecorderChoices(mic = true, face = true, taps = true), RecorderChoices())
    }

    @Test
    fun theChosenSpeedFollowsAnExplicitSaveAndTheFirstRead() {
        val store = SharedPrefsPlaybackSpeedStore(context)

        runBlocking { store.save(1.75f) }
        assertEquals(1.75f, store.chosen.value, 0f)

        val fresh = SharedPrefsPlaybackSpeedStore(context)
        assertEquals("a store that has not been asked yet shows the default", 1f, fresh.chosen.value, 0f)
        assertEquals(1.75f, runBlocking { fresh.speed() }, 0f)
        assertEquals("and learns the saved speed once asked", 1.75f, fresh.chosen.value, 0f)
    }

    @Test
    fun aRestoreGivesTheSpeedAndBoostToAPhoneThatChoseNoneAndLeavesItsOwn() {
        val old = PrefsOfTheirOwn(context, "old")
        val new = PrefsOfTheirOwn(context, "new")
        try {
            runBlocking {
                SharedPrefsPlaybackSpeedStore(old).save(1.5f)
                SharedPrefsVolumeBoostStore(old).save(VolumeBoost.AUTO)
                SharedPrefsPlaybackSpeedStore(new).saveSkipSilence(false)
                SharedPrefsPlaybackSpeedStore(old).saveSkipSilence(true)
            }
            val saved = playerChoicesOf(old).export()

            playerChoicesOf(new).restore(saved)

            val speeds = SharedPrefsPlaybackSpeedStore(new)
            assertEquals(1.5f, runBlocking { speeds.speed() }, 0f)
            assertFalse("chosen on this phone, so it stays", runBlocking { speeds.skipSilence() })
            assertEquals(VolumeBoost.AUTO, runBlocking { SharedPrefsVolumeBoostStore(new).boost() })
        } finally {
            old.clear()
            new.clear()
        }
    }

    @Test
    fun aStoredSpeechAwareBoostBecomesEvenOutOnceAndIsNeverWrittenAgain() {
        for (way in listOf("MEASURE", "LIFT")) for (was in listOf(null) + VolumeBoost.entries) {
            val phone = PrefsOfTheirOwn(context, "speech-aware")
            try {
                assertUpgradedOnce(phone, way, was)
            } finally {
                phone.clear()
            }
        }
    }

    private fun assertUpgradedOnce(phone: Context, way: String, was: VolumeBoost?) {
        val settings = phone.getSharedPreferences("totum_settings", Context.MODE_PRIVATE)
        if (was != null) runBlocking { SharedPrefsVolumeBoostStore(phone).save(was) }
        settings.edit().putString("speech_gate", way).commit()

        val upgraded = SharedPrefsVolumeBoostStore(phone)

        val expected = if (was == VolumeBoost.AUTO) VolumeBoost.EVEN_OUT else was
        assertEquals("$was with $way", expected, upgraded.boostChosen())
        assertFalse("the old value is gone", settings.contains("speech_gate"))

        runBlocking { upgraded.save(VolumeBoost.AUTO) }
        assertEquals("a later choice stays", VolumeBoost.AUTO, SharedPrefsVolumeBoostStore(phone).boostChosen())
        assertFalse(settings.contains("speech_gate"))
    }

    private fun playerChoicesOf(phone: Context) = object : BackupService.BackupSettings {
        override fun export(): Map<String, String> = emptyMap()
        override fun restore(values: Map<String, String>) = Unit
    }.withPlayerChoices(SharedPrefsPlaybackSpeedStore(phone), SharedPrefsVolumeBoostStore(phone))

    private class PrefsOfTheirOwn(base: Context, private val phone: String) : ContextWrapper(base) {
        private val used = mutableSetOf<String>()

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("test-$phone-$name".also(used::add), mode)

        fun clear() = used.forEach { baseContext.deleteSharedPreferences(it) }
    }

    @Test
    fun snoozedNotificationKeysAreRememberedAndHandedBack() {
        val keys = SnoozedKeys(context)
        val ours = setOf("batch-a-test|1", "batch-a-test|2", "batch-a-test|3")
        try {
            ours.forEach(keys::add)
            assertTrue(SnoozedKeys(context).contains("batch-a-test|2"))

            keys.remove(setOf("batch-a-test|2"))
            assertFalse(SnoozedKeys(context).contains("batch-a-test|2"))
            assertTrue(SnoozedKeys(context).contains("batch-a-test|1"))
        } finally {
            keys.remove(ours)
        }
    }
}
