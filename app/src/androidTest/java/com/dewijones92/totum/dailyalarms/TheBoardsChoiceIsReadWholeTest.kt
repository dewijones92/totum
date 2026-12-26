package com.dewijones92.totum.dailyalarms

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.WordsOfANotification
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class TheBoardsChoiceIsReadWholeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @After
    fun tidy() {
        PhoneInHand.shell("cmd statusbar collapse")
        manager.cancel(ALONE, ALONE_ID)
        letters(1f)
    }

    /** Android can miss a change that comes right after another, so it is asked again, from another size. */
    private fun letters(scale: Float) {
        val changed = (1..TRIES).any { attempt ->
            if (attempt > 1) PhoneInHand.shell("settings put system font_scale ${scale + A_LITTLE}")
            PhoneInHand.shell("settings put system font_scale $scale")
            PhoneInHand.eventually(CHANGES_IN_MS) { context.resources.configuration.fontScale == scale }
        }
        assertTrue("the letters did not become $scale", changed)
    }

    private fun board(): Notification {
        val off = listOf(DailyAlarm(DailyAlarmController.PICKUP_ID), DailyAlarm.FRIDGE.copy(enabled = false))
        val at = Instant.parse("2026-10-05T09:00:00Z")
        return DailyAlarmNotifications(context).board(alarmBoard(off, emptyMap(), at, ZoneOffset.UTC))
    }

    @Test
    fun onANarrowScreenNoButtonIsCutWhateverTheSizeOfTheLetters() {
        val cut = SIZES.associateWith { size ->
            letters(size)
            WordsOfANotification.buttonsCutShort(context, board())
        }

        assertEquals(SIZES.associateWith { emptyList<String>() }, cut)
    }

    @Test
    fun inTheShadeWithOrdinaryLetters() = inTheShade(1f, "board-choose")

    @Test
    fun inTheShadeWithTheLargestLettersThatLeaveRoomForTwoButtons() = inTheShade(1.15f, "board-choose-larger-letters")

    @Test
    fun inTheShadeWithTheLargestLetters() = inTheShade(2f, "board-choose-largest-letters")

    /** In a group of its own, or Android would fold it into one line with the app's other notifications. */
    private fun inTheShade(size: Float, name: String) {
        letters(size)
        manager.notify(ALONE, ALONE_ID, Notification.Builder.recoverBuilder(context, board()).setGroup(ALONE).build())
        PhoneInHand.shell("cmd statusbar expand-notifications")

        val opened = PhoneInHand.eventually {
            val seen = PhoneInHand.whereOnTheScreen("Choose alarms") != null
            if (!seen) {
                PhoneInHand.whereIsTheOneDescribedAs("Expand")?.let(PhoneInHand::touch)
                Thread.sleep(OPENS_IN_MS)
            }
            seen
        }
        TestShots.take(name)
        assertTrue("the opened board was not in the shade", opened)
    }

    private companion object {
        val SIZES = listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)
        const val ALONE = "board-alone"
        const val ALONE_ID = 7_396
        const val OPENS_IN_MS = 700L
        const val CHANGES_IN_MS = 3_000L
        const val TRIES = 4
        const val A_LITTLE = 0.05f
    }
}
