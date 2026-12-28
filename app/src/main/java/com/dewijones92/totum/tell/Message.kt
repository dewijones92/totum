package com.dewijones92.totum.tell

/**
 * Something the app tells whoever is holding the phone, in passing. Which of the two it is, is said where it is told,
 * never guessed from the words: a [Failure] is never cut short by something that went well.
 */
sealed interface Message {
    val words: String
    val tag: String
    val button: MessageButton?
    val secondaryButton: MessageButton? get() = null

    /** What it is about, where a newer message or [Teller.withdraw] has to find it. */
    val about: String?

    data class Plain(
        override val words: String,
        override val tag: String,
        override val button: MessageButton? = null,
        override val about: String? = null,
        override val secondaryButton: MessageButton? = null,
    ) : Message

    /** Of several that wait and are [about] the same thing, only the newest is told. */
    data class Failure(
        override val words: String,
        override val tag: String,
        override val button: MessageButton? = null,
        override val about: String? = null,
        override val secondaryButton: MessageButton? = null,
    ) : Message
}

/** What can be done about a message, offered for [atLeastMs] however few words it has. */
class MessageButton(
    val label: String,
    val atLeastMs: Long = READING_AT_LEAST_MS,
    val onTap: () -> Unit,
)

internal val Message.hasButtons: Boolean get() = button != null || secondaryButton != null

/** Went well and has nothing to tap: the only kind that may give way to a newer one. */
internal val Message.isPassing: Boolean get() = this is Message.Plain && !hasButtons

/** Offers something about what was done just now, such as an Undo. */
internal val Message.answersATap: Boolean get() = this is Message.Plain && hasButtons

/** A toast has no button, and cuts what is longer than [A_TOAST_SHOWS]. */
internal val Message.outlivesAToast: Boolean
    get() = hasButtons || (this is Message.Failure && words.length > A_TOAST_SHOWS)

/** For the log of a phone's report: what kind of message, and never its words. */
internal val Message.kind: String
    get() = (if (this is Message.Failure) "failure" else "plain") + (if (hasButtons) " with a button" else "") +
        " [$tag, ${words.length} characters]"

/** Long enough to read [message], from 4 to 10 seconds, and never shorter than its button asks for. */
internal fun readingTimeMs(message: Message): Long = maxOf(
    (BEFORE_READING_MS + message.words.length * PER_CHARACTER_MS).coerceIn(READING_AT_LEAST_MS, READING_AT_MOST_MS),
    message.button?.atLeastMs ?: 0,
    message.secondaryButton?.atLeastMs ?: 0,
)

/**
 * The most characters a toast shows whole on Android 15 with letters twice as large, measured on a phone 320 dp wide.
 * Android cuts a toast after two lines.
 */
internal const val A_TOAST_SHOWS = 36

private const val BEFORE_READING_MS = 1_500L
private const val PER_CHARACTER_MS = 60L
private const val READING_AT_LEAST_MS = 4_000L
private const val READING_AT_MOST_MS = 10_000L
