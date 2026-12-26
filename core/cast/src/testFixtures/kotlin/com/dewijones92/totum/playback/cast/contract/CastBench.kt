package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl

public interface CastBench : AutoCloseable {
    public val control: CastControl
    public val placeMs: Long
    public val playing: Boolean
    public val volume: Int
    public val saidToBeAFilm: Boolean?
    public fun look()
    public fun playsAt(positionMs: Long)
    public fun pausedByItsOwnRemote()
    public fun finishes()
    public fun refusesWhatComes()
    public fun goesAway()
    public fun comesBack()
}

public enum class CastPromise {
    STARTS_AT_ITS_PLACE,
    PAUSED_STAYS_PAUSED,
    FOLLOWS_THE_TVS_OWN_REMOTE,
    SEEKS,
    A_REAL_END_IS_AN_END,
    A_FAILURE_IS_NO_END,
    A_FAILURE_IS_TOLD,
    A_LOST_DEVICE_SAYS_SO_AND_KEEPS_THE_PLACE,
    PLAYS_AGAIN_AFTER_IT_WAS_LOST,
    PLAYS_AGAIN_AFTER_IT_WAS_LET_GO,
    VOLUME_OR_AN_HONEST_REFUSAL,
    A_FILM_IS_CALLED_A_FILM,
}
