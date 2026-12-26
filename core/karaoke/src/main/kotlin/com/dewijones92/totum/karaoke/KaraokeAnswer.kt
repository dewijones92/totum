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
}

public inline fun <T, R> KaraokeAnswer<T>.then(next: (T) -> KaraokeAnswer<R>): KaraokeAnswer<R> = when (this) {
    is KaraokeAnswer.Ok -> next(value)
    is KaraokeAnswer.No -> this
}

public fun <T> KaraokeAnswer<T>.orNull(): T? = (this as? KaraokeAnswer.Ok)?.value
