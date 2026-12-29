package com.dewijones92.totum.doors

import android.provider.AlarmClock
import android.provider.MediaStore
import androidx.annotation.StringRes
import com.dewijones92.totum.R

enum class DoorLevel(@StringRes val words: Int) {
    OPENS(R.string.door_level_opens),
    CLOCK(R.string.door_level_clock),
    STEERS(R.string.door_level_steers),
}

enum class Entrance(val entry: String) {
    OPEN("OtherAppsActivity"),
    TIMERS("TimerEntrance"),
    ALARMS("AlarmEntrance"),
    STEERING("SteeringEntrance"),
    MAIN("MainActivity"),
}

enum class AppDoor(
    val knock: String,
    val level: DoorLevel,
    val entrance: Entrance,
    @StringRes val help: Int,
    val read: (Letter) -> Read,
) {
    SET_TIMER(
        AlarmClock.ACTION_SET_TIMER,
        DoorLevel.CLOCK,
        Entrance.TIMERS,
        R.string.door_set_timer,
        ::readTimer,
    ),
    DISMISS_TIMER(
        AlarmClock.ACTION_DISMISS_TIMER,
        DoorLevel.CLOCK,
        Entrance.TIMERS,
        R.string.door_dismiss_timer,
        { Read.Understood(Knock.QuietTimers) },
    ),
    SHOW_TIMERS(
        AlarmClock.ACTION_SHOW_TIMERS,
        DoorLevel.OPENS,
        Entrance.OPEN,
        R.string.door_show_timers,
        { Read.Understood(Knock.ShowTimers) },
    ),
    SET_ALARM(
        AlarmClock.ACTION_SET_ALARM,
        DoorLevel.OPENS,
        Entrance.ALARMS,
        R.string.door_set_alarm,
        ::readAlarm,
    ),
    SHOW_ALARMS(
        AlarmClock.ACTION_SHOW_ALARMS,
        DoorLevel.OPENS,
        Entrance.OPEN,
        R.string.door_show_alarms,
        { Read.Understood(Knock.ShowAlarms) },
    ),
    TIMER_LINK(
        "totum://timer",
        DoorLevel.OPENS,
        Entrance.OPEN,
        R.string.door_timer_link,
        ::readTimerLink,
    ),
    PART_LINK(
        "totum://part",
        DoorLevel.OPENS,
        Entrance.MAIN,
        R.string.door_part_link,
        { Read.Elsewhere },
    ),
    SEARCH_LINK(
        "totum://search",
        DoorLevel.OPENS,
        Entrance.MAIN,
        R.string.door_search_link,
        { Read.Elsewhere },
    ),
    SUBSCRIPTIONS_LINK(
        "totum://subscriptions",
        DoorLevel.OPENS,
        Entrance.MAIN,
        R.string.door_subscriptions_link,
        { Read.Elsewhere },
    ),
    PLAY_FROM_SEARCH(
        MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH,
        DoorLevel.OPENS,
        Entrance.OPEN,
        R.string.door_play_from_search,
        ::readSearch,
    ),
    PLAY(
        "$OWN_ACTION.PLAY",
        DoorLevel.STEERS,
        Entrance.STEERING,
        R.string.door_play,
        { Read.Understood(Knock.Play) },
    ),
    PAUSE(
        "$OWN_ACTION.PAUSE",
        DoorLevel.STEERS,
        Entrance.STEERING,
        R.string.door_pause,
        { Read.Understood(Knock.Pause) },
    ),
    NEXT(
        "$OWN_ACTION.NEXT",
        DoorLevel.STEERS,
        Entrance.STEERING,
        R.string.door_next,
        { Read.Understood(Knock.Next) },
    ),
    SLEEP_TIMER(
        "$OWN_ACTION.SLEEP_TIMER",
        DoorLevel.STEERS,
        Entrance.STEERING,
        R.string.door_sleep_timer,
        ::readSleep,
    ),
    ADD_TO_QUEUE(
        "$OWN_ACTION.ADD_TO_QUEUE",
        DoorLevel.STEERS,
        Entrance.STEERING,
        R.string.door_add_to_queue,
        { readVideo(it, Knock::AddToQueue) },
    ),
    DOWNLOAD(
        "$OWN_ACTION.DOWNLOAD",
        DoorLevel.STEERS,
        Entrance.STEERING,
        R.string.door_download,
        { readVideo(it, Knock::Download) },
    ),
    ;

    val isLink: Boolean get() = knock.startsWith(LINK)

    companion object {
        private const val LINK = "totum://"

        fun knockedOn(action: String?, link: String?): AppDoor? =
            entries.firstOrNull { if (it.isLink) it.knock == link else it.knock == action }
    }
}

private const val OWN_ACTION = "com.dewijones92.totum.action"
