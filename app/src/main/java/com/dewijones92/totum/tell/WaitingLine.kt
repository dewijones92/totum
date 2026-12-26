package com.dewijones92.totum.tell

/**
 * A [message] told [at] that moment and not read yet. One [forTheBarOnly] was a toast already, or was on the bar until
 * something covered it. [standsFor] has the tag of every failure it tells: more than one where it tells the rest.
 */
internal class Told(
    val message: Message,
    val at: Long,
    val forTheBarOnly: Boolean = false,
    val cameBack: Boolean = false,
    val standsFor: List<String> = listOf(message.tag),
) {
    fun forTheBar(cameBack: Boolean) = Told(message, at, forTheBarOnly = true, cameBack, standsFor)
}

/**
 * What waits to be read, and which is next.
 *
 * - What answers a tap of this moment, such as an Undo, comes before everything else.
 * - Of what went well only the newest waits, and so it is with failures about the same thing.
 * - At most [MOST_FAILURES] failures wait as themselves. From the next one on it is the newest, and one line that says
 *   how many more there were, in the words of [rest].
 * - What waits for the bar only is dropped once it is old: whatever failed may have worked since.
 */
internal class WaitingLine(private val rest: (tags: List<String>) -> String, private val note: (String) -> Unit) {
    private val waiting = ArrayDeque<Told>()

    val isEmpty: Boolean get() = waiting.isEmpty()

    /** Those a toast can still tell. */
    val forAToast: List<Told> get() = waiting.filterNot { it.forTheBarOnly }

    fun add(new: Told) {
        if (new.message.isPassing) waiting.removeAll { it.message.isPassing }
        if (new.message is Message.Failure && new.message.about != null) dropOlderAbout(new.message.about)
        waiting += new
        if (new.message is Message.Failure) gather(new)
    }

    private fun dropOlderAbout(what: String) {
        val older = waiting.filter { (it.message as? Message.Failure)?.about == what }
        waiting.removeAll(older)
        older.forEach { note("a newer one is about the same, so this one is not told: ${it.message.kind}") }
    }

    private fun gather(newest: Told) {
        val others = waiting.filter { it !== newest && it.message is Message.Failure }
        if (others.size < MOST_FAILURES && others.none { it.standsFor.size > 1 }) return
        val tags = others.flatMap { it.standsFor }
        waiting.removeAll(others)
        waiting += Told(
            message = Message.Failure(rest(tags), THE_REST),
            at = newest.at,
            forTheBarOnly = others.all { it.forTheBarOnly },
            standsFor = tags,
        )
        note("${tags.size} failures wait behind the newest, one line tells them: ${tags.groupingBy { it }.eachCount()}")
    }

    /** [covered] was on the bar, so it is the first of its kind to come back. */
    fun putBack(covered: Told) {
        val overtaken = covered.message.isPassing && waiting.any { it.message.isPassing }
        if (!overtaken) waiting.addFirst(covered)
    }

    fun next(): Told? {
        val next = waiting.firstOrNull { it.message.answersATap } ?: waiting.firstOrNull()
        return next?.also { waiting.remove(it) }
    }

    /** Takes [due] out, save what a toast does not tell well enough: that stays, for the bar. */
    fun toldAsToasts(due: List<Told>) {
        val stay = due.filter { it.message.outlivesAToast }.map { it.forTheBar(it.cameBack) }
        val firstOfThem = waiting.indexOfFirst { it in due }.coerceAtLeast(0)
        waiting.removeAll(due)
        waiting.addAll(firstOfThem, stay)
    }

    fun dropTheOld(now: Long) {
        val old = waiting.filter { it.forTheBarOnly && now - it.at > it.message.keptForMs }
        waiting.removeAll(old)
        old.forEach { note("too old to tell after ${now - it.at}ms, dropped: ${it.message.kind}") }
    }

    fun takeBack(why: String, which: (Message) -> Boolean) {
        val gone = waiting.filter { which(it.message) }
        waiting.removeAll(gone)
        gone.forEach { note("taken back before it was read, $why: ${it.message.kind}") }
    }

    private val Message.keptForMs: Long get() = if (answersATap) AN_OFFER_KEPT_FOR_MS else A_FAILURE_KEPT_FOR_MS

    internal companion object {
        const val MOST_FAILURES = 3
        const val A_FAILURE_KEPT_FOR_MS = 2 * 60_000L
        const val AN_OFFER_KEPT_FOR_MS = 10 * 60_000L
        private const val THE_REST = "the rest"
    }
}
