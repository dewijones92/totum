package com.dewijones92.totum.dailyalarms

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.WordsOfANotification
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class TheBoardsChoiceIsReadWholeTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @After
    fun tidy() {
        PhoneInHand.shell("cmd statusbar collapse")
        manager.cancel(ALONE, ALONE_ID)
        letters(1f)
        AlarmBoardService.reconcile(context, (context as TotumApplication).container.dailyAlarms.board())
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

    private fun twoAlarmsOff(): AlarmBoard {
        val off = listOf(DailyAlarm(DailyAlarmController.PICKUP_ID), DailyAlarm.FRIDGE.copy(enabled = false))
        return alarmBoard(off, emptyMap(), Instant.parse("2026-10-05T09:00:00Z"), ZoneOffset.UTC)
    }

    private fun board(): Notification = DailyAlarmNotifications(context).board(twoAlarmsOff())

    private fun buttonsOfThePinnedBoard(): List<String> = manager.activeNotifications
        .firstOrNull { it.id == DailyAlarmNotifications.BOARD_ID && it.tag == null }
        ?.notification?.actions.orEmpty().map { it.title.toString() }

    private fun assertThePinnedBoardOffers(vararg buttons: String) {
        PhoneInHand.eventually { buttonsOfThePinnedBoard() == buttons.toList() }
        assertEquals(buttons.toList(), buttonsOfThePinnedBoard())
    }

    @Test
    fun thePinnedBoardFollowsTheSizeOfTheLetters() {
        letters(1f)
        AlarmBoardService.reconcile(context, twoAlarmsOff())
        assertThePinnedBoardOffers("Choose alarms", "⚡ Quick alarm")

        letters(1.5f)
        assertThePinnedBoardOffers("Choose alarms")

        letters(1f)
        assertThePinnedBoardOffers("Choose alarms", "⚡ Quick alarm")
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

    private fun offered() = PhoneInHand.whereOnTheScreen("Choose alarms") != null

    /** A paused player's card above the board can push its buttons off a small screen. */
    private fun scrollTheShade() = with(context.resources.displayMetrics) {
        val x = widthPixels / 2
        PhoneInHand.shell("input swipe $x ${heightPixels * 4 / 5} $x ${heightPixels / 2} $SCROLLS_IN_MS")
        Thread.sleep(OPENS_IN_MS)
        PhoneInHand.shell("cmd statusbar expand-notifications")
    }

    /** In a group of its own, or Android would fold it into one line with the app's other notifications. */
    private fun inTheShade(size: Float, name: String) {
        letters(size)
        manager.notify(ALONE, ALONE_ID, Notification.Builder.recoverBuilder(context, board()).setGroup(ALONE).build())
        PhoneInHand.shell("cmd statusbar expand-notifications")

        val opened = PhoneInHand.eventually(OPENED_WITHIN_MS) {
            offered() || run {
                PhoneInHand.whereIsTheOneDescribedAs("Expand")?.let(PhoneInHand::touch)
                Thread.sleep(OPENS_IN_MS)
                if (!offered()) scrollTheShade()
                offered()
            }
        }
        TestShots.take(name)
        assertTrue("the opened board was not in the shade", opened)
    }

    private companion object {
        val SIZES = listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)
        const val ALONE = "board-alone"
        const val ALONE_ID = 7_396
        const val OPENS_IN_MS = 700L
        const val OPENED_WITHIN_MS = 20_000L
        const val SCROLLS_IN_MS = 400L
        const val CHANGES_IN_MS = 3_000L
        const val TRIES = 4
        const val A_LITTLE = 0.05f
    }
}
