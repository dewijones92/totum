package com.dewijones92.totum.doors

import android.app.Activity
import android.app.Instrumentation
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.clock.ClockActivity
import com.dewijones92.totum.clock.ClockEvent
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.dailyalarms.DailyAlarmsActivity
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.tell.MessagePlace
import com.dewijones92.totum.ui.search.SearchRequests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class WhatAKnockDoesTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = FakeAppContainer()
    private val doors get() = container.appDoors
    private val noted = Instrumentation.ActivityResult(Activity.RESULT_OK, null)
    private val pages = listOf(ClockActivity::class, DailyAlarmsActivity::class, MainActivity::class)
        .associate { it.java.name to instrumentation.addMonitor(it.java.name, noted, true) }

    private fun opened(page: Class<*>) = pages.getValue(page.name).hits

    private val timers get() = container.clock.view.value.timers
    private val answered get() = doors.lately.value.first().answered

    @Before
    @After
    fun nothingWaits() {
        SearchRequests.consumed()
        FilledTimers.taken()
    }

    @After
    fun noMorePagesAreNoted() = pages.values.forEach(instrumentation::removeMonitor)

    private fun knock(door: AppDoor, fill: Intent.() -> Unit = {}) = instrumentation.runOnMainSync {
        val intent = Intent(door.knock).setComponent(door.entrance.on(context)).apply(fill)
        doors.answer(context, intent) { Asker("org.example.automation", "An automation app") }
    }

    private fun letThemSteer() = doors.switches.choose(DoorChoices(steering = true), "a test")

    @Test
    fun aTimerStartsAndItsPageOpensUnlessAskedNotTo() {
        knock(AppDoor.SET_TIMER) { putExtra(AlarmClock.EXTRA_LENGTH, 90).putExtra(AlarmClock.EXTRA_MESSAGE, "Tea") }
        assertEquals(listOf("Tea" to 90_000L), timers.map { it.face.name to it.lengthMs })
        assertEquals("An automation app", timers.single().askedBy)
        assertEquals(1, opened(ClockActivity::class.java))
        assertTrue(answered)
    }

    @Test
    fun aLinkFillsATimerInAndStartsNothing() {
        instrumentation.runOnMainSync {
            val link = Intent(Intent.ACTION_VIEW, Uri.parse("totum://timer?length=20m&name=Eggs"))
            doors.answer(context, link.setComponent(Entrance.OPEN.on(context))) { null }
        }
        assertEquals(emptyList<Any>(), timers)
        assertEquals(Knock.FillTimer(1_200_000, "Eggs"), FilledTimers.waiting.value)
        assertEquals(1, opened(ClockActivity::class.java))
    }

    @Test
    fun aLockedClockRefusesATimer() {
        container.clock.padlock.set(true, "a test")
        knock(AppDoor.SET_TIMER) { putExtra(AlarmClock.EXTRA_LENGTH, 90) }
        assertEquals(emptyList<Any>(), timers)
        assertFalse(answered)
    }

    @Test
    fun aRingingTimerIsQuietedButNotWhileTheClockIsLocked() {
        val clock = container.clock
        knock(AppDoor.DISMISS_TIMER)
        assertFalse("nothing rang", answered)
        knock(AppDoor.SET_TIMER) { putExtra(AlarmClock.EXTRA_LENGTH, 1).putExtra(AlarmClock.EXTRA_SKIP_UI, true) }
        val rings = PhoneInHand.eventually {
            clock.tell(ClockEvent.Look, "a test")
            clock.sounding.value.isNotEmpty()
        }
        assertTrue("it does not ring", rings)
        clock.padlock.set(true, "a test")
        knock(AppDoor.DISMISS_TIMER)
        assertFalse("it got past the padlock", answered)
        assertEquals(1, clock.sounding.value.size)
        clock.padlock.set(false, "a test")
        knock(AppDoor.DISMISS_TIMER)
        assertTrue("it was not quieted", answered)
        assertEquals(emptySet<String>(), clock.sounding.value)
    }

    @Test
    fun aThousandWrongKnocksLeaveAFewLinesAndARightOneIsStillAnswered() {
        val wrong = listOf(AppDoor.PLAY.knock, "com.dewijones92.totum.action.DELETE")
            .map { Intent(it).setComponent(Entrance.OPEN.on(context)) }
        Breadcrumbs.clear()
        instrumentation.runOnMainSync {
            repeat(500) { wrong.forEach { knock -> doors.answer(context, knock) { null } } }
        }
        val lines = Breadcrumbs.snapshot().count { it.tag == DoorKeeper.TAG }
        assertTrue("$lines lines", lines in 1..DoorKeeper.MOST_STRAYS + 2)
        assertTrue("${doors.lately.value.size} notes", doors.lately.value.size <= DoorKeeper.MOST_STRAYS + 1)
        knock(AppDoor.SHOW_TIMERS)
        assertTrue(answered)
    }

    @Test
    fun theKidLockShutsAllOfThem() {
        letThemSteer()
        container.kidLock.lock("a test")
        listOf(AppDoor.SET_TIMER, AppDoor.SHOW_ALARMS, AppDoor.PLAY, AppDoor.PLAY_FROM_SEARCH).forEach {
            knock(it) { putExtra(AlarmClock.EXTRA_LENGTH, 90) }
            assertFalse(it.name, answered)
        }
        assertEquals(emptyList<Any>(), timers)
        pages.forEach { (page, noted) -> assertEquals(page, 0, noted.hits) }
        container.kidLock.unlock("a test")
    }

    @Test
    fun anAlarmIsFilledInAndNotSet() {
        knock(AppDoor.SET_ALARM) {
            putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 5)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        assertEquals(1, opened(DailyAlarmsActivity::class.java))
        assertTrue(container.dailyAlarms.view.value.oneOffs.isEmpty())
    }

    @Test
    fun steeringIsRefusedUntilItIsSwitchedOn() {
        listOf(AppDoor.PLAY, AppDoor.PAUSE, AppDoor.NEXT, AppDoor.SLEEP_TIMER, AppDoor.DOWNLOAD).forEach {
            knock(it) { putExtra(MINUTES, 5) }
            assertFalse(it.name, answered)
        }
        assertEquals(SleepTimerState.Off, container.sleepTimer.state.value)
        letThemSteer()
        knock(AppDoor.SLEEP_TIMER) { putExtra(MINUTES, 5) }
        assertTrue(answered)
        assertNotEquals(SleepTimerState.Off, container.sleepTimer.state.value)
        container.sleepTimer.cancel()
    }

    @Test
    fun aVideoGoesToTheEndOfTheQueueAndCanBeTakenOutAgain() {
        val teller = container.teller
        MessagePlace().let { page ->
            teller.enter(page)
            teller.focus(page, true)
        }
        letThemSteer()
        knock(AppDoor.ADD_TO_QUEUE) { putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/watch?v=trainVideo1") }
        val queued = { container.playbackQueue.state.value.entries.map { it.item.item.id.value } }
        assertTrue("queued: ${queued()}", PhoneInHand.eventually { queued() == listOf("trainVideo1") })
        assertTrue("no Undo", PhoneInHand.eventually { teller.showing.value?.message?.button != null })
        instrumentation.runOnMainSync { teller.buttonTapped(checkNotNull(teller.showing.value)) }
        assertTrue("queued: ${queued()}", PhoneInHand.eventually { queued().isEmpty() })
    }

    @Test
    fun playFromSearchOpensTheSearchAndOffersTheSwitch() {
        knock(AppDoor.PLAY_FROM_SEARCH) { putExtra(SearchManager.QUERY, "slow piano") }
        assertEquals("slow piano", SearchRequests.requested.value?.query)
        assertEquals(1, opened(MainActivity::class.java))
        assertNull("it played", container.playbackController.state.value)
        assertFalse(doors.switches.choices.value.steering)
    }

    @Test
    fun androidKnowsTheEntrancesAndTheSteeringOneIsShut() {
        val manager = context.packageManager
        fun finds(door: AppDoor) = manager.queryIntentActivities(Intent(door.knock), 0)
            .any { it.activityInfo.packageName == context.packageName }
        listOf(AppDoor.SET_TIMER, AppDoor.SHOW_TIMERS, AppDoor.SET_ALARM, AppDoor.PLAY_FROM_SEARCH).forEach {
            assertTrue(it.name, finds(it))
        }
        assertFalse("steering is open before anybody switched it on", finds(AppDoor.PLAY))
    }
}
