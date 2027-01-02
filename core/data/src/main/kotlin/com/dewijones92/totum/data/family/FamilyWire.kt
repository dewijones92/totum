package com.dewijones92.totum.data.family

import kotlinx.serialization.Serializable

/** What the home server passes between a phone and a device it controls. It can read who and when, and not what. */
public object FamilyWire {
    public const val ASK: String = "/family/ask"
    public const val LISTEN: String = "/family/listen"
    public const val ANSWER: String = "/family/answer"
    public const val TELL: String = "/family/tell"
    public const val LOOK: String = "/family/look"
    public val PATHS: Set<String> = setOf(ASK, LISTEN, ANSWER, TELL, LOOK)

    public const val LISTEN_MS: Long = 15_000
    public const val ASK_MS: Long = 10_000

    /** While nobody looks. A look ends the waiting at once, so nothing is slower for it. */
    public const val IDLE_LISTEN_MS: Long = 45_000

    /** Between two listenings. */
    public const val HEARD_WITHIN_MS: Long = 25_000
    public const val WATCHED_FOR_MS: Long = 30_000

    /** Of sealed letters in one request: it stays under 900 KB, and any web server on the way lets it through. */
    public const val MOST_CHARACTERS: Int = 810_000

    public const val PAIR: String = "pair"
    public const val ORDER: String = "order"
}

/** One request's worth of a letter that is too long for one. It counts when all [of] them are there, and not before. */
@Serializable
public data class Piece(val letter: String, val index: Int, val of: Int)

/** These parts in as many requests as they need. */
public fun List<String>.inRequests(): List<List<String>> {
    val requests = mutableListOf(mutableListOf<String>())
    forEach { part ->
        val last = requests.last()
        if (last.isEmpty() || last.sumOf { it.length } + part.length <= FamilyWire.MOST_CHARACTERS) {
            last += part
        } else {
            requests += mutableListOf(part)
        }
    }
    return requests
}

/** [once] is the number of the device that is asked, and [back] is the asker's, for the answer. */
@Serializable
public data class FamilyAsk(
    val to: String,
    val from: String,
    val kind: String,
    val once: String = "",
    val back: String = "",
    val parts: List<String>,
    val piece: Piece? = null,
) {
    override fun toString(): String = "FamilyAsk($kind, ${parts.sumOf { it.length }} characters)"
}

@Serializable
public data class PassedAsk(val id: String, val ask: FamilyAsk)

/** [once] is a fresh number for the next ask, and [knowsWatched] whether this device thinks that somebody looks. */
@Serializable
public data class FamilyListen(
    val me: String,
    val once: String,
    val knowsWatched: Boolean = false,
    val waitMs: Long = FamilyWire.LISTEN_MS,
)

@Serializable
public data class FamilyHeard(
    val asks: List<PassedAsk> = emptyList(),
    val watched: Boolean = false,
    /** False when the home server has started again and holds no state of this device. */
    val holdsState: Boolean = false,
)

/**
 * [no] is a word of [FamilyNo], in the open: without the secret nothing can be sealed. [once] is empty for
 * whoever is not the controller.
 */
@Serializable
public data class FamilyAnswer(
    val me: String,
    val ask: String,
    val once: String,
    val parts: List<String> = emptyList(),
    val no: String? = null,
)

@Serializable
public data class FamilyPassed(val how: How, val answer: FamilyAnswer? = null) {
    @Serializable
    public enum class How {
        ANSWERED,

        /** Nobody listens there. It was not kept. */
        ASLEEP,

        /** It was not fetched in time, and never will be. */
        NOT_FETCHED,

        /** It was fetched. What came of it is not known. */
        UNANSWERED,
        BUSY,

        /** This piece is kept until the others are there. */
        MORE,
    }
}

public enum class FamilyNo { NOT_PAIRED, TOO_LATE, NOT_UNDERSTOOD }

/** [mark] is the revision of rows, in the open, so that nobody is sent the rows they have. */
@Serializable
public data class SealedState(val once: String, val parts: List<String>, val mark: String = "")

/** What plays now, and the rows only when they are others than those told before. */
@Serializable
public data class FamilyTold(
    val me: String,
    val now: SealedState,
    val rows: SealedState? = null,
    val piece: Piece? = null,
)

@Serializable
public data class FamilyLook(val devices: List<LookedAt>)

/** [holds] is the [SealedState.mark] of the rows the phone has already. */
@Serializable
public data class LookedAt(val device: String, val holds: String? = null)

@Serializable
public data class FamilySights(val devices: List<FamilySight>)

@Serializable
public data class FamilySight(
    val device: String,
    val heardAgoMs: Long? = null,
    val toldAgoMs: Long? = null,
    val listens: Boolean = false,
    val once: String = "",
    val now: SealedState? = null,
    val rows: SealedState? = null,
)

/** Not [ok] when the home server has no room for it now. */
@Serializable
public data class FamilyOk(val ok: Boolean = true)
