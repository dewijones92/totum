package com.dewijones92.totum.parts

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.bedtime.BedtimeActivity
import com.dewijones92.totum.clock.ClockActivity
import com.dewijones92.totum.dailyalarms.DailyAlarmsActivity
import com.dewijones92.totum.exsurge.ExsurgeActivity
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.recorder.RecorderActivity
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.FILTER_FIELD_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAGE_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG
import com.dewijones92.totum.workapps.WorkAppsQuietActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The real app, with no page of it open, from the intent behind an icon and from a link. */
class APartOpensLikeItsOwnAppTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = (context as TotumApplication).container
    private val clockPages = ActivityWatch(ClockActivity::class.java)
    private val mainPages = ActivityWatch(MainActivity::class.java)
    private val recorderPages = ActivityWatch(RecorderActivity::class.java)
    private val screens = mapOf(
        TotumPart.CLOCK to clockPages,
        TotumPart.RECORDER to recorderPages,
        TotumPart.ALARMS to ActivityWatch(DailyAlarmsActivity::class.java),
        TotumPart.WORK_APPS to ActivityWatch(WorkAppsQuietActivity::class.java),
        TotumPart.BEDTIME to ActivityWatch(BedtimeActivity::class.java),
        TotumPart.EXSURGE to ActivityWatch(ExsurgeActivity::class.java),
    )
    private val watches = screens.values + mainPages

    @Before
    fun fromTheHomeScreen() {
        watches.forEach((context as Application)::registerActivityLifecycleCallbacks)
        PhoneInHand.wake()
        goHome()
    }

    @After
    fun leave() {
        container.kidLock.unlock("the test is over")
        PartRequests.movedOn("the test is over")
        PartRequests.consumed()
        goHome()
        watches.forEach((context as Application)::unregisterActivityLifecycleCallbacks)
    }

    private fun goHome() {
        if (totumIsInFront) PhoneInHand.shell("input keyevent KEYCODE_HOME")
        check(PhoneInHand.eventually { !totumIsInFront }) { "still not at home: ${PhoneInHand.inFront()}" }
    }

    private fun back() = PhoneInHand.shell("input keyevent KEYCODE_BACK").let { }

    private fun tapTheIconOf(part: TotumPart, locked: Boolean = false) =
        context.startActivity(HomeIconActivity.intent(context, part, locked))

    private fun follow(link: String) =
        PhoneInHand.shell("am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d $link")

    private fun isShown(part: TotumPart) = isShown(partHomeTag(part))

    private fun isShown(tag: String) = takesTheKeys(hasTestTag(tag))

    private fun takesTheKeys(what: SemanticsMatcher) = PhoneInHand.eventually(OPENS_IN_MS) {
        compose.onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false)
            .any { (it.root as? ViewRootForTest)?.view?.hasWindowFocus() == true }
    }

    private val theRecordersDialog
        get() = hasText(context.getString(R.string.recorder_dialog_title)) and hasAnyAncestor(isDialog())

    private val totumIsInFront get() = context.packageName in PhoneInHand.inFront()

    @Test
    fun statsOpensFromItsIconAndBackIsTheHomeScreen() {
        tapTheIconOf(TotumPart.STATS)
        assertTrue("Stats is not shown: ${PhoneInHand.inFront()}", isShown(TotumPart.STATS))
        TestShots.take("part-stats-from-its-icon")
        back()
        assertTrue("back stayed in Totum: ${PhoneInHand.inFront()}", PhoneInHand.eventually { !totumIsInFront })
    }

    @Test
    fun aPartLeftOpenBelongsToTotumOnceTotumIsOpenedByItsOwnIcon() {
        tapTheIconOf(TotumPart.STATS)
        assertTrue("Stats is not shown: ${PhoneInHand.inFront()}", isShown(TotumPart.STATS))
        goHome()
        context.startActivity(checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)))
        assertTrue("Totum did not open", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
        assertTrue("Stats is gone", isShown(TotumPart.STATS))
        back()
        assertTrue("the Library is not shown: ${PhoneInHand.inFront()}", isShown(LIBRARY_LIST_TAG))
        assertTrue("back left Totum: ${PhoneInHand.inFront()}", totumIsInFront)
    }

    @Test
    fun backOutOfSettingsIsAccountAndThenTheHomeScreenWhenAccountCameFromItsIcon() {
        tapTheIconOf(TotumPart.ACCOUNT)
        assertTrue("Account is not shown: ${PhoneInHand.inFront()}", isShown(TotumPart.ACCOUNT))
        compose.onNode(hasText(context.getString(R.string.settings)) and hasClickAction()).performClick()
        assertTrue("Settings is not shown", isShown(FILTER_FIELD_TAG))
        back()
        assertTrue("back did not show Account: ${PhoneInHand.inFront()}", isShown(TotumPart.ACCOUNT))
        back()
        assertTrue("back stayed in Totum: ${PhoneInHand.inFront()}", PhoneInHand.eventually { !totumIsInFront })
    }

    @Test
    fun theClockOpensFromItsIconAndBackIsTheHomeScreen() {
        tapTheIconOf(TotumPart.CLOCK)
        assertTrue("the clock is not shown", PhoneInHand.eventually(OPENS_IN_MS) { clockPages.inFront })
        assertTrue("the clock does not take the keys: ${PhoneInHand.inFront()}", isShown(TotumPart.CLOCK))
        assertFalse("Totum's own page came up as well", mainPages.inFront)
        back()
        assertTrue("back stayed in Totum: ${PhoneInHand.inFront()}", PhoneInHand.eventually { !totumIsInFront })
    }

    @Test
    fun aLinkOpensAPageAndBackLeavesTotum() {
        follow("totum://part/history")
        assertTrue("History is not shown: ${PhoneInHand.inFront()}", isShown(TotumPart.HISTORY))
        back()
        assertTrue("back stayed in Totum: ${PhoneInHand.inFront()}", PhoneInHand.eventually { !totumIsInFront })
    }

    @Test
    fun aLinkToAPartWithItsOwnScreenGoesBackToWhereTheLinkWas() {
        assertEquals(TotumPart.entries.filter { it.opens is PartOpens.Screen }.toSet(), screens.keys)
        screens.forEach { (part, pages) ->
            follow("totum://part/${part.key}")
            assertTrue("${part.key} is not shown", PhoneInHand.eventually(OPENS_IN_MS) { pages.inFront })
            val offer = hasTestTag(partHomeTag(part))
            // Android can lose the recorder's window: docs/todos/the-recorders-window-is-lost-as-it-opens.md
            val itsOwn = if (part == TotumPart.RECORDER) theRecordersDialog else offer
            assertTrue("${part.key} without $itsOwn: ${PhoneInHand.inFront()}", takesTheKeys(itsOwn))
            back()
            val left = PhoneInHand.eventually { !totumIsInFront }
            assertTrue("back from ${part.key} stayed in Totum: ${PhoneInHand.inFront()}", left)
            assertFalse("Totum's own page is there after ${part.key}", mainPages.inFront)
        }
    }

    @Test
    fun aLinkCannotLockThePhoneAndNobodyElseReachesTheIconsDoor() {
        follow("totum://part/kids-corner?lock=1")
        assertTrue("Totum did not open", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
        val door = "${context.packageName}/${HomeIconActivity::class.java.name}"
        val said = PhoneInHand.shell("am start -n $door -d totum://part/kids-corner --ez part.lock true")
        assertFalse("locked by $said", PhoneInHand.eventually(A_MOMENT_MS) { container.kidLock.locked.value })
    }

    @Test
    fun theLockedIconOfTheKidsCornerStartsTheGamesLocked() {
        assertFalse("locked before the icon was tapped", container.kidLock.locked.value)
        tapTheIconOf(TotumPart.KIDS_CORNER, locked = true)
        try {
            assertTrue("the icon did not lock", PhoneInHand.eventually(OPENS_IN_MS) { container.kidLock.locked.value })
            assertEquals(LockedOver.GAMES, container.kidLock.over.value)
            assertTrue("the games are not shown: ${PhoneInHand.inFront()}", isShown(KIDS_STAGE_TAG))
        } finally {
            unlockAndLeaveNoQuestionAboutThePin()
        }
    }

    private fun unlockAndLeaveNoQuestionAboutThePin() {
        container.kidLock.unlock("the test is over")
        PhoneInHand.leaveThePin()
        PhoneInHand.sleep()
        PhoneInHand.wake()
    }

    @Test
    fun aKeyOfALaterTotumOpensTotumAndSaysSo() {
        follow("totum://part/time-machine")
        assertTrue("Totum did not open", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
        follow("totum://part/time-machine")
        assertTrue("nothing was said", itIsSaidThatThePartIsUnknown())
    }

    @Test
    fun aKeyOfALaterTotumIsAnsweredWithNothingOfTotumOpenToo() {
        val tasks = context.getSystemService(ActivityManager::class.java)
        tasks.appTasks.forEach { it.finishAndRemoveTask() }
        assertTrue("Totum is still open", PhoneInHand.eventually { tasks.appTasks.isEmpty() })
        val before = mainPages.created
        follow("totum://part/time-machine")
        assertTrue("no page was opened", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.created > before })
        assertTrue("Totum is not in front", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
        assertTrue("nothing was said", itIsSaidThatThePartIsUnknown())
    }

    private fun itIsSaidThatThePartIsUnknown(): Boolean {
        val words = context.getString(R.string.part_unknown)
        return PhoneInHand.eventually(OPENS_IN_MS) {
            compose.onAllNodesWithText(words).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private companion object {
        const val OPENS_IN_MS = 20_000L
        const val A_MOMENT_MS = 3_000L
    }
}
