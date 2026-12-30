package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.targets.QueueChange
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a phone wants of a device it controls. [holds] is the revision of the rows it has. */
@Serializable
public sealed interface FamilyOrder {
    @Serializable
    @SerialName("control")
    public data class Control(val control: TargetControl, val holds: Long = 0) : FamilyOrder

    @Serializable
    @SerialName("queue")
    public data class Queue(val request: TargetQueueRequest, val holds: Long = 0) : FamilyOrder

    /** The phone lets go of the device. */
    @Serializable
    @SerialName("over")
    public data object Over : FamilyOrder
}

/** What came of an order. */
public enum class FamilyOutcome {
    DONE,

    /** A game is open, and what would make a sound over it waits as the next item. */
    WAITS_FOR_THE_GAME,

    /** A game is open, and there is no item to put next, so nothing was done. */
    NOT_DURING_A_GAME,

    /** The phone's list is out of date. */
    STALE,
    NOTHING_PLAYABLE,

    /** This version cannot do it from afar. */
    NOT_FROM_AFAR,
    ;

    public companion object {
        public fun of(word: String): FamilyOutcome? = entries.firstOrNull { it.name == word }
    }
}

/** [outcome] is a word of [FamilyOutcome], or of a later version. */
@Serializable
public data class FamilyDone(
    val outcome: String,
    val now: FamilyNow,
    val rows: FamilyRows? = null,
    /** In the place of [rows], for a phone that holds the ones before. With neither, they were told beside this. */
    val change: QueueChange? = null,
)

/**
 * [state] has no rows: they are in [FamilyRows], under [TargetState.revision]. Which of two is newer is told by [count]
 * within one [run] of the app there, and never by a clock, for clocks are put back.
 */
@Serializable
public data class FamilyNow(
    val state: TargetState,
    val run: String,
    val count: Long,
    val over: Boolean = false,
    /** Something on the way does not let the rows through. */
    val tooLong: Boolean = false,
)

@Serializable
public data class FamilyRows(val revision: Long, val entries: List<TargetEntry>)
