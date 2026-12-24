package com.dewijones92.totum.settings

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.CaptionChoice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** ADR 123: off stays off across app restarts, so it is read back here by a second instance over the same file. */
class SubtitlesOffSurvivesARestartTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun leaveNothingBehind() {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun preferences() = SharedPrefsAppPreferences(context, PREFS)

    @Test
    fun aFreshPhoneHasThemOnInEnglish() {
        assertEquals(CaptionChoice(on = true, language = "en"), preferences().settings.value.captions)
    }

    @Test
    fun offIsStillOffAndRemembersItsLanguage() {
        preferences().setCaptions(CaptionChoice(on = false, language = "cy"))
        assertEquals(CaptionChoice(on = false, language = "cy"), preferences().settings.value.captions)

        preferences().setCaptions(CaptionChoice(on = true, language = "cy"))
        assertEquals(CaptionChoice(on = true, language = "cy"), preferences().settings.value.captions)
    }

    private companion object {
        const val PREFS = "subtitles_off_test_settings"
    }
}
