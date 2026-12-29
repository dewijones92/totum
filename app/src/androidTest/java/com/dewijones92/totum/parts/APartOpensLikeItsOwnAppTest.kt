package com.dewijones92.totum.parts

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.clock.ClockActivity
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.ui.TestShots
import org.junit.After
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

    @Before
    fun fromTheHomeScreen() {
        listOf(clockPages, mainPages).forEach((context as Application)::registerActivityLifecycleCallbacks)
        PhoneInHand.wake()
        goHome()
    }

    @After
    fun leave() {
        container.kidLock.unlock("the test is over")
        PartRequests.movedOn("the test is over")
        PartRequests.consumed()
        goHome()
        listOf(clockPages, mainPages).forEach((context as Application)::unregisterActivityLifecycleCallbacks)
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

    private fun isShown(part: TotumPart) = PhoneInHand.eventually(OPENS_IN_MS) {
        compose.onAllNodesWithTag(partHomeTag(part)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    }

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
    fun theClockOpensFromItsIconAndBackIsTheHomeScreen() {
        tapTheIconOf(TotumPart.CLOCK)
        assertTrue("the clock is not shown", PhoneInHand.eventually(OPENS_IN_MS) { clockPages.inFront })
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
    fun aLinkCannotLockThePhoneAndNobodyElseReachesTheIconsDoor() {
        follow("totum://part/kids-corner?lock=1")
        assertTrue("Totum did not open", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
        val door = "${context.packageName}/${HomeIconActivity::class.java.name}"
        val said = PhoneInHand.shell("am start -n $door -d totum://part/kids-corner --ez part.lock true")
        assertFalse("locked by $said", PhoneInHand.eventually(A_MOMENT_MS) { container.kidLock.locked.value })
    }

    @Test
    fun aKeyOfALaterTotumOpensTotumAndSaysSo() {
        context.startActivity(MainActivity.intent(context, openPlayer = false))
        assertTrue("Totum did not open", PhoneInHand.eventually(OPENS_IN_MS) { mainPages.inFront })
        follow("totum://part/time-machine")
        val words = context.getString(R.string.part_unknown)
        val isSaid = PhoneInHand.eventually(OPENS_IN_MS) {
            compose.onAllNodesWithText(words).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        assertTrue("nothing was said", isSaid)
    }

    private companion object {
        const val OPENS_IN_MS = 20_000L
        const val A_MOMENT_MS = 3_000L
    }
}
