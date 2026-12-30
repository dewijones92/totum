package com.dewijones92.totum.ui.player

/** What the Watch Later button knows. It is asked of the account where the button is seen, and never guessed. */
enum class WatchLaterMark {
    NOT_READ,
    READING,

    /** The account was asked and did not say. */
    UNKNOWN,
    SAVED,
    NOT_SAVED,
    ;

    /** True or false where it is known, and null where the button says neither. */
    val saved: Boolean?
        get() = when (this) {
            SAVED -> true
            NOT_SAVED -> false
            NOT_READ, READING, UNKNOWN -> null
        }

    companion object {
        fun of(saved: Boolean?): WatchLaterMark = when (saved) {
            true -> SAVED
            false -> NOT_SAVED
            null -> UNKNOWN
        }
    }
}
