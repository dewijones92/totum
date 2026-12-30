package com.dewijones92.totum.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.CaptionPick
import org.junit.Assert.assertEquals
import org.junit.Test

/** The button works out by itself which captions are shown. Here Media3's own score says whether it is right. */
@OptIn(UnstableApi::class)
class ThePhoneShowsTheCaptionsThatTheButtonNamesTest {

    private val player = Media3sScore(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test
    fun theyAgreeForEveryWayToWriteALanguage() {
        for ((wanted, offered) in CASES) {
            assertEquals("$wanted of $offered", player.shown(offered, wanted), CaptionPick.shown(offered, wanted))
        }
    }

    private class Media3sScore(context: Context) : DefaultTrackSelector(context) {
        /** The best score, and the first of equals. */
        fun shown(offered: List<String>, wanted: String): Int? {
            val asked = Util.normalizeLanguageCode(wanted)
            val scores = offered.map { getFormatLanguageScore(Format.Builder().setLanguage(it).build(), asked, false) }
            return scores.indices.maxByOrNull { scores[it] }?.takeIf { scores[it] > 0 }
        }
    }

    private companion object {
        val CASES = listOf(
            "en-US" to listOf("en-GB", "en"),
            "en" to listOf("en-GB", "en-orig"),
            "en" to listOf("en-GB", "eng"),
            "fi" to listOf("fil"),
            "fi" to listOf("fil", "fi"),
            "en-US" to listOf("cy", "en-GB", "en-AU"),
            "en-GB" to listOf("eng"),
            "zh-Hans" to listOf("zh-TW", "zh-Hans-HK", "zh"),
            "pt_BR" to listOf("pt-PT", "pt-br"),
            "cy" to listOf("en", "cym"),
            "en" to listOf("cy", "fr"),
            "en" to emptyList(),
        )
    }
}
