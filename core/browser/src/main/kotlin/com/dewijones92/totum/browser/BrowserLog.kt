package com.dewijones92.totum.browser

import com.dewijones92.totum.common.Diag

public enum class Happened {
    ENGINE_STARTED,
    ENGINE_IS_OLD,
    AD_BLOCKER_READY,
    AD_BLOCKER_FAILED,
    WENT_ON_WITHOUT_AD_BLOCKER,
    PAGE_OPENED,
    PAGE_FAILED,
    PAGE_CRASHED,
    PAGE_CAME_TO_NOTHING,
    TAB_OPENED,
    TAB_CLOSED,
    PRIVATE_TAB_OPENED,
    PRIVATE_TABS_CLOSED,
    TAB_REFUSED_TOO_MANY,
    LEFTOVERS_DELETED,
    CLEARED,
    CLEAR_FAILED,
    WALL_HOME_NETWORK,
    WALL_ANOTHER_APP,
    WALL_NOT_A_PAGE,
    WISH_REFUSED,
    WISH_ASKED,
    WINDOW_REFUSED,
    FILE_REFUSED,
    DOOR_OPENED,
    DOOR_SHUT_KID_LOCK,
    DOOR_SHUT_NO_ANSWER,
    DOOR_SHUT_OTHER,
    DOORSTEP_FAILED,
    DOORSTEP_LEFT,
    DOORSTEP_PASSED_AFTER_MS,
    SCREEN_AWAKE_ON,
    SCREEN_AWAKE_OFF,
    FULL_SCREEN_ON,
    FULL_SCREEN_OFF,
}

public object BrowserLog {
    private const val TAG = "browser"
    private val counts = java.util.EnumMap<Happened, Int>(Happened::class.java)

    @Synchronized
    public fun happened(what: Happened, number: Long? = null) {
        val times = counts.merge(what, 1, Int::plus)
        val said = what.name.lowercase().replace('_', ' ')
        Diag.log(TAG, "dewidebug $said [times=$times${number?.let { " number=$it" }.orEmpty()}]")
    }

    @Synchronized
    public fun count(what: Happened): Int = counts[what] ?: 0
}

public val WhyNot.happened: Happened
    get() = when (this) {
        WhyNot.ANOTHER_APP -> Happened.WALL_ANOTHER_APP
        WhyNot.HOME_NETWORK -> Happened.WALL_HOME_NETWORK
        WhyNot.NOT_A_PAGE -> Happened.WALL_NOT_A_PAGE
    }

public val DoorAnswer.happened: Happened
    get() = when (this) {
        is DoorAnswer.Open -> Happened.DOOR_OPENED
        is DoorAnswer.Shut -> when (why) {
            WhyShut.KID_LOCK -> Happened.DOOR_SHUT_KID_LOCK
            WhyShut.TOTUM_DOES_NOT_ANSWER -> Happened.DOOR_SHUT_NO_ANSWER
            WhyShut.HOME_NETWORK, WhyShut.NOT_A_PAGE -> Happened.DOOR_SHUT_OTHER
        }
    }
