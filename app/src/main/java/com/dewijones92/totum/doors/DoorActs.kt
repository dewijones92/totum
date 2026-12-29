package com.dewijones92.totum.doors

import android.app.NotificationManager
import android.content.Context
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.clock.BigOf
import com.dewijones92.totum.clock.ClockActivity
import com.dewijones92.totum.clock.ClockEvent
import com.dewijones92.totum.clock.ClockMachine
import com.dewijones92.totum.clock.Face
import com.dewijones92.totum.clock.lengthWords
import com.dewijones92.totum.dailyalarms.DailyAlarmsActivity
import com.dewijones92.totum.dailyalarms.NewAlarmStart
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.ui.common.LONG_OFFER_MS
import com.dewijones92.totum.ui.search.SearchRequests

internal class DoorActs(
    private val context: Context,
    private val container: AppContainer,
    private val switches: DoorSwitches,
    private val asker: Asker?,
) {
    private val who = context.nameOf(asker)
    private val steering = DoorSteering(context, container, who)

    fun act(knock: Knock): Answer = when (knock) {
        is Knock.StartTimer -> startTimer(knock)
        is Knock.FillTimer -> fillTimer(knock)
        Knock.QuietTimers -> quietTimers()
        Knock.ShowTimers -> opened("the clock") { context.startActivity(ClockActivity.intent(context)) }
        is Knock.FillAlarm -> opened("a new alarm, filled in and not saved") {
            context.startActivity(
                DailyAlarmsActivity.newAlarm(context, NewAlarmStart(knock.name, knock.at, knock.days)),
            )
        }
        Knock.ShowAlarms -> opened("the alarms") { context.startActivity(DailyAlarmsActivity.intent(context)) }
        is Knock.PlayFromSearch -> playFromSearch(knock.words)
        Knock.Play -> steering.play()
        Knock.Pause -> steering.pause()
        Knock.Next -> steering.next()
        is Knock.SleepIn -> steering.sleepIn(knock.minutes)
        is Knock.AddToQueue -> steering.addToQueue(knock.video)
        is Knock.Download -> steering.download(knock.video)
    }

    private fun opened(what: String, open: () -> Unit): Answer {
        open()
        return Answer("opened $what")
    }

    private fun startTimer(knock: Knock.StartTimer): Answer {
        if (container.clock.padlock.locked.value) return clockIsLocked()
        val id = container.clock.start(Face(knock.name), knock.lengthMs, "another app", askedBy = who)
        if (id == null) {
            val words = context.getString(R.string.clock_not_started, ClockMachine.MOST_TIMERS)
            container.teller.failed(words, DoorKeeper.TAG)
            return Answer("refused by the clock", ClockSays.TOO_MANY_TIMERS)
        }
        val length = context.resources.lengthWords(knock.lengthMs)
        container.teller.wentWell(context.getString(R.string.door_timer_started, who, length), DoorKeeper.TAG)
        val seenAnyway = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val quietly = knock.quietly && seenAnyway
        if (!quietly) context.startActivity(ClockActivity.intent(context, BigOf.Timer(id)))
        return Answer(
            "started timer $id of ${knock.lengthMs}ms, asked to stay quiet=${knock.quietly}, page opened=${!quietly}",
        )
    }

    private fun fillTimer(knock: Knock.FillTimer): Answer {
        if (container.clock.padlock.locked.value) return clockIsLocked()
        FilledTimers.fill(knock)
        return opened("the clock, filled in and not started") { context.startActivity(ClockActivity.intent(context)) }
    }

    private fun quietTimers(): Answer {
        if (container.clock.padlock.locked.value) return clockIsLocked()
        val sounding = container.clock.sounding.value
        val quieted = sounding.count { !container.clock.tell(ClockEvent.Quiet(it), "another app").refused }
        if (quieted == 0) {
            container.teller.wentWell(context.getString(R.string.door_nothing_rings), DoorKeeper.TAG)
        }
        return Answer(
            "quieted $quieted of ${sounding.size} ended timers",
            ClockSays.NOTHING_RINGS.takeIf { quieted == 0 },
        )
    }

    private fun clockIsLocked(): Answer {
        container.teller.failed(context.getString(R.string.door_clock_locked), DoorKeeper.TAG)
        return Answer("refused, the clock's padlock is on", ClockSays.LOCKED)
    }

    private fun playFromSearch(words: String): Answer {
        val mayPlay = switches.choices.value.steering
        if (mayPlay && words.isNotEmpty()) return steering.playTheFirstFound(words)
        if (mayPlay) return steering.play()
        if (words.isNotEmpty()) SearchRequests.request(words, via = "another app that wanted to play it")
        context.startActivity(MainActivity.intent(context, openPlayer = false))
        container.teller.tell(
            Message.Plain(
                context.getString(R.string.door_wanted_to_play, who),
                DoorKeeper.TAG,
                MessageButton(context.getString(R.string.doors_steering), LONG_OFFER_MS, ::letThemSteer),
            ),
        )
        return Answer("opened the search with ${words.length} characters; steering is off")
    }

    private fun letThemSteer() {
        val before = switches.choices.value
        switches.choose(before.copy(steering = true), "tapped on the message of a knock")
        container.teller.tell(
            Message.Plain(
                context.getString(R.string.door_steering_is_on),
                DoorKeeper.TAG,
                MessageButton(context.getString(R.string.undo), LONG_OFFER_MS) {
                    switches.choose(switches.choices.value.copy(steering = before.steering), "undo")
                },
            ),
        )
    }
}
