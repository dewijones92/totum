package com.dewijones92.totum.tell

/** Somewhere that can show a message: the shell, a page with a window of its own, or a sheet. */
class MessagePlace

/** The [message] now on the bar of [place]. */
data class Shown(val id: Long, val message: Message, val place: MessagePlace)

/** What is to be done now, and in how many ms to look [again]. */
internal class Look(val showing: Shown?, val toasts: List<Message>, val again: Long?)

/**
 * The rules of what is told, where and for how long. It holds no clock and starts nothing: whoever has it says what
 * happened and when, and then asks it to [look].
 *
 * - The place whose window has the focus shows the message. While a menu, a dialog or a sheet has it, the page behind
 *   is dimmed or covered, so the message waits for the focus: at most [FOCUS_WITHIN_MS], and then it is a toast.
 * - A failure that a toast would cut, and anything with a button, is kept after that toast for the bar.
 * - A failure always has its reading time. What went well gives way after [GIVES_WAY_AFTER_MS] once something waits,
 *   and of several of those that wait only the newest is kept.
 */
internal class MessageBoard(
    private val readingMs: (Message) -> Long = ::readingTimeMs,
    private val note: (String) -> Unit = {},
) {
    private class Told(val message: Message, val at: Long)

    private val line = ArrayDeque<Told>()
    private val kept = ArrayDeque<Told>()
    private val present = LinkedHashSet<MessagePlace>()
    private val focused = HashSet<MessagePlace>()

    private var showing: Shown? = null
    private var told: Told? = null
    private var shownAt = 0L
    private var endsAt = 0L
    private var ids = 0L

    private var last: Told? = null
    private var unfocusedSince = LONG_AGO
    private var emptySince = LONG_AGO

    private val here: MessagePlace? get() = present.lastOrNull { it in focused }
    private val somethingWaits: Boolean get() = line.isNotEmpty() || kept.isNotEmpty()
    private val mayGiveWay: Boolean get() = here != null && somethingWaits && showing?.message?.isPassing == true

    fun tell(message: Message, now: Long) {
        if (repeats(message, now)) return note("the same words again, dropped: ${message.kind}")
        val new = Told(message, now)
        last = new
        if (message.isPassing) line.removeAll { it.message.isPassing }
        line += new
    }

    // One failure can reach us through several collectors within milliseconds. Two Undos with the same words are two.
    private fun repeats(message: Message, now: Long): Boolean {
        val before = last ?: return false
        val canRepeat = message.isPassing || message is Message.Failure
        return canRepeat && before.message.words == message.words && now - before.at < SAME_WORDS_WITHIN_MS
    }

    fun enter(place: MessagePlace) {
        present += place
    }

    fun leave(place: MessagePlace, now: Long) = watchingTheFocus(now) {
        if (present.remove(place) && present.isEmpty()) emptySince = now
    }

    fun focus(place: MessagePlace, has: Boolean, now: Long) = watchingTheFocus(now) {
        if (has) focused += place else focused -= place
    }

    private inline fun watchingTheFocus(now: Long, change: () -> Unit) {
        val had = here != null
        change()
        if (had && here == null) unfocusedSince = now
    }

    /** Ends [id] if it is still the one shown, and says whether it was. */
    fun end(id: Long, why: String): Boolean {
        val shown = showing?.takeIf { it.id == id } ?: return false
        note("$why: ${shown.message.kind}")
        showing = null
        told = null
        return true
    }

    fun forget() {
        line.clear()
        kept.clear()
        last = null
        showing?.let { end(it.id, "forgotten") }
    }

    fun look(now: Long): Look {
        val place = here
        kept.removeAll { now - it.at > KEPT_FOR_MS }
        endWhatIsOver(now)
        val toasts = if (place == null) takeWhatCannotWait(now) else emptyList()
        if (place != null) {
            showing = showing?.let { if (it.place === place) it else it.copy(place = place) } ?: next(now, place)
        }
        return Look(showing, toasts, again(now))
    }

    private fun endWhatIsOver(now: Long) {
        val shown = showing ?: return
        when {
            now >= endsAt -> end(shown.id, "its time was up")
            mayGiveWay && now >= shownAt + GIVES_WAY_AFTER_MS -> end(shown.id, "gave way to the next")
            here == null && shown.message is Message.Failure && now >= unfocusedSince + FOCUS_WITHIN_MS -> {
                told?.let { kept.addFirst(it) }
                end(shown.id, "covered before it was read, so it comes back")
            }
        }
    }

    private fun next(now: Long, place: MessagePlace): Shown? {
        val next = kept.removeFirstOrNull() ?: line.removeFirstOrNull() ?: return null
        val reading = readingMs(next.message)
        told = next
        shownAt = now
        endsAt = now + reading
        note("on the bar for ${reading}ms, ${now - next.at}ms after it was told: ${next.message.kind}")
        return Shown(++ids, next.message, place)
    }

    private fun toastAt(waiting: Told): Long =
        if (present.isEmpty()) emptySince + FOCUS_WITHIN_MS else maxOf(waiting.at, unfocusedSince) + FOCUS_WITHIN_MS

    private fun takeWhatCannotWait(now: Long): List<Message> {
        val due = line.filter { now >= toastAt(it) }
        line.removeAll(due)
        for (waited in due) {
            val message = waited.message
            val back = message.button != null || (message is Message.Failure && message.words.length > A_TOAST_SHOWS)
            if (back) kept += waited
            val why = if (present.isEmpty()) "no page to show it" else "no focus after ${now - waited.at}ms"
            note("a toast, $why${if (back) ", and kept for the bar" else ""}: ${message.kind}")
        }
        return due.map { it.message }
    }

    private fun again(now: Long): Long? {
        val moments = buildList {
            if (showing != null) add(endsAt)
            if (mayGiveWay) add(shownAt + GIVES_WAY_AFTER_MS)
            if (here == null) {
                if (showing?.message is Message.Failure) add(unfocusedSince + FOCUS_WITHIN_MS)
                line.forEach { add(toastAt(it)) }
            }
        }
        return moments.minOrNull()?.let { (it - now).coerceAtLeast(1) }
    }

    internal companion object {
        const val GIVES_WAY_AFTER_MS = 2_000L

        /** The way out for a menu or a sheet that stays open. One that closes gives the focus back in 50 to 270 ms. */
        const val FOCUS_WITHIN_MS = 600L
        const val SAME_WORDS_WITHIN_MS = 1_000L
        const val KEPT_FOR_MS = 10 * 60_000L
        private const val LONG_AGO = Long.MIN_VALUE / 2
    }
}
