package com.dewijones92.totum.karaoke

public sealed interface KaraokeAnswer<out T> {
    public data class Ok<out T>(public val value: T) : KaraokeAnswer<T>
    public data class No(public val why: KaraokeProblem) : KaraokeAnswer<Nothing>
}

public enum class KaraokeProblem {
    NO_ADDRESS,
    NO_ANSWER,
    NOT_THERE,
    NEWER_THAN_THIS_APP,
    NOT_UNDERSTOOD,
    SONG_IS_GONE,
    NO_FILE_FOR_THIS,
    ;

    public companion object {
        /** Not found, and gone. Anything else is trouble at the page, which says nothing about its address. */
        private val NOT_THERE_ANY_MORE = setOf(404, 410)

        /** Why a file of the page could not be read, from the [httpStatus] of its answer, or null when it gave none. */
        public fun ofNoFile(httpStatus: Int?): KaraokeProblem =
            if (httpStatus in NOT_THERE_ANY_MORE) NOT_THERE else NO_ANSWER
    }
}

public inline fun <T, R> KaraokeAnswer<T>.then(next: (T) -> KaraokeAnswer<R>): KaraokeAnswer<R> = when (this) {
    is KaraokeAnswer.Ok -> next(value)
    is KaraokeAnswer.No -> this
}

public fun <T> KaraokeAnswer<T>.orNull(): T? = (this as? KaraokeAnswer.Ok)?.value
