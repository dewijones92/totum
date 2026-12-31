package com.dewijones92.totum.playback.cast

import android.content.Context
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.tv.PlaysFrom
import com.dewijones92.totum.playback.cast.tv.RememberedTv
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TvStay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrefsPairedTvsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    private var now = 1_000_000L

    private fun openedAgain() = PrefsPairedTvs(context, NAME) { now }

    @After
    fun tidy() = prefs.edit { clear() }

    @Test
    fun aTvFromBeforeTheQuestionIsStillPairedAndNotAnswered() {
        prefs.edit { putString("tv_old", "its secret") }

        assertEquals("its secret", openedAgain().secretFor("old"))
        assertEquals(null, openedAgain().stayOf("old"))
    }

    @Test
    fun anAnswerIsKeptAndAVisitIsForgottenWithItsPlaceWhenItIsOver() {
        openedAgain().keep("mine", "a secret", StayChoice.MINE)
        openedAgain().keep("visited", "a secret", StayChoice.VISIT)
        openedAgain().remember(RememberedTv("visited", "A TV", "192.0.2.7", 8766))
        assertEquals(TvStay.Mine, openedAgain().stayOf("mine"))
        assertEquals(TvStay.Visit(now + DAY_MS), openedAgain().stayOf("visited"))
        assertEquals(1, openedAgain().remembered().size)

        now += DAY_MS

        assertEquals(emptyList<RememberedTv>(), openedAgain().remembered())
        assertEquals(null, openedAgain().secretFor("visited"))
        assertEquals(setOf("tv_mine", "stay_mine"), prefs.all.keys)
    }

    @Test
    fun whatIsNotedOutlivesTheAppAndWhatIsOwedOutlivesTheTv() {
        openedAgain().keep("tv", "a secret", StayChoice.MINE)
        openedAgain().notes.went("tv", PlaysFrom.HOME)
        openedAgain().notes.wasLetIn("tv")
        assertEquals(PlaysFrom.HOME, openedAgain().notes.lastWay("tv"))
        assertEquals(emptySet<String>(), openedAgain().notes.owed())

        openedAgain().forget("tv")

        assertEquals(null, openedAgain().notes.lastWay("tv"))
        assertEquals(setOf("tv"), openedAgain().notes.owed())
        openedAgain().notes.wasSignedOut("tv")
        assertEquals(emptySet<String>(), prefs.all.keys)
    }

    @Test
    fun anAnswerTheTvHasNotHeardIsKeptAndEndsNothing() {
        openedAgain().keep("off", "a secret")
        openedAgain().answer("off", StayChoice.VISIT)

        now += 2 * DAY_MS

        assertEquals("a secret", openedAgain().secretFor("off"))
        assertEquals(StayChoice.VISIT, openedAgain().choiceFor("off"))
        assertEquals("no visit has begun, so none has an end", null, openedAgain().stayOf("off"))
        openedAgain().forget("off")
        assertEquals(emptySet<String>(), prefs.all.keys)
    }

    private companion object {
        const val NAME = "totum_paired_tvs_stay_test"
        const val DAY_MS = 86_400_000L
    }
}
