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
 * - A failure always has its reading time. What went well gives way after [GIVES_WAY_AFTER_MS] once something waits.
 * - What is covered while it is on the bar comes back with its whole time: a failure always, an offer once. Covered
 *   within [SEEN_AFTER_MS], as when it is told just as a sheet opens, it was not told at all and waits again.
 *
 * [WaitingLine] has the rules of who is next.
 */
internal class MessageBoard(
    private val readingMs: (Message) -> Long = ::readingTimeMs,
    rest: (tags: List<String>) -> String = { "+${it.size}" },
    private val note: (String) -> Unit = {},
) {
    private val line = WaitingLine(rest, note)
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
    private val mayGiveWay: Boolean get() = here != null && !line.isEmpty && showing?.message?.isPassing == true
    private val hardlySeen: Boolean get() = showing != null && unfocusedSince - shownAt < SEEN_AFTER_MS
    private val comesBack: Boolean
        get() = told?.let { it.message is Message.Failure || (it.message.answersATap && !it.cameBack) } == true

    fun tell(message: Message, now: Long) {
        if (repeats(message, now)) return note("the same words again, dropped: ${message.kind}")
        val new = Told(message, now)
        last = new
        line.add(new)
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

    /** Takes back those messages [which] says, whether they wait or are on the bar. */
    fun takeBack(why: String, which: (Message) -> Boolean) {
        line.takeBack(why, which)
        last = last?.takeUnless { which(it.message) }
        showing?.takeIf { which(it.message) }?.let { end(it.id, "taken back from the bar, $why") }
    }

    fun look(now: Long): Look {
        val place = here
        endWhatIsOver(now)
        line.dropTheOld(now)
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
            here != null || now < unfocusedSince + FOCUS_WITHIN_MS -> Unit
            hardlySeen -> {
                told?.let(line::putBack)
                end(shown.id, "covered as it came, so it waits again")
            }
            comesBack -> {
                told?.let { line.putBack(it.forTheBar(cameBack = true)) }
                end(shown.id, "covered before it was read, so it comes back")
            }
        }
    }

    private fun next(now: Long, place: MessagePlace): Shown? {
        val next = line.next() ?: return null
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
        val due = line.forAToast.filter { now >= toastAt(it) }
        line.toldAsToasts(due)
        for (waited in due) {
            val why = if (present.isEmpty()) "no page to show it" else "no focus after ${now - waited.at}ms"
            val back = if (waited.message.outlivesAToast) ", and kept for the bar" else ""
            note("a toast, $why$back: ${waited.message.kind}")
        }
        return due.map { it.message }
    }

    private fun again(now: Long): Long? {
        val moments = buildList {
            if (showing != null) add(endsAt)
            if (mayGiveWay) add(shownAt + GIVES_WAY_AFTER_MS)
            if (here == null) {
                if (hardlySeen || comesBack) add(unfocusedSince + FOCUS_WITHIN_MS)
                line.forAToast.forEach { add(toastAt(it)) }
            }
        }
        return moments.minOrNull()?.let { (it - now).coerceAtLeast(1) }
    }

    internal companion object {
        const val GIVES_WAY_AFTER_MS = 2_000L

        /** The way out for a menu or a sheet that stays open. One that closes gives the focus back in 50 to 270 ms. */
        const val FOCUS_WITHIN_MS = 600L
        const val SEEN_AFTER_MS = 500L
        const val SAME_WORDS_WITHIN_MS = 1_000L
        private const val LONG_AGO = Long.MIN_VALUE / 2
    }
}
