package com.dewijones92.totum.data.ask.state

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.testing.LargeLibrary
import com.dewijones92.totum.data.testing.PlainGathering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.random.Random

class StateGatheringTest {

    @Test
    fun `groups, usage events and the event log are gathered as they were when each was worked out from the start`() {
        var hidden = 0
        (1..LIBRARIES).forEach { seed ->
            val inputs = LargeLibrary(seed, scale = MIDDLING).inputs()
            val state = AppStateBuilder.gather(inputs).state
            val plain = PlainGathering(inputs).over(state)

            assertEquals("library $seed", emptyList<Any>(), differences(plain.queue.items, state.queue.items))
            assertEquals("library $seed", emptyList<Any>(), differences(plain.otherStats, state.otherStats))
            assertEquals("library $seed", emptyList<Any>(), differences(plain.events, state.events))
            assertTrue("library $seed differs in another list", plain == state)
            assertTrue("no item is in a group", state.queue.items.any { it.sourceGroups.isNotEmpty() })
            hidden += state.events.count { HIDDEN in it.message } + state.otherStats.count { HIDDEN in it.detail }
        }
        assertTrue("no title was hidden", hidden > 0)
    }

    @Test
    fun `a hidden title is taken out of a message whatever letters and capitals it is written in`() {
        val inputs = withTitles(TITLES)
        val plain = PlainGathering(inputs)

        val messages = AppStateBuilder.gather(inputs).state.events.map { it.message }

        inputs.events.zip(messages).forEach { (event, message) ->
            assertEquals(event.message, plain.shownText(event.message), message)
        }
        val changed = inputs.events.zip(messages).count { (_, message) -> HIDDEN in message }
        assertTrue("$changed of ${messages.size} messages held a hidden title", changed > messages.size / 4)
        assertTrue("every message held one", changed < messages.size)
    }

    private fun <T> differences(expected: List<T>, actual: List<T>): List<Pair<T, T>> =
        expected.zip(actual).filter { (one, other) -> one != other }.take(MOST_SHOWN)

    private fun withTitles(titles: List<String>): AppStateInputs {
        val random = Random(SEED)
        val library = LargeLibrary(scale = SMALL).inputs()
        val entries = library.queue.entries.take(titles.size).zip(titles) { entry, title ->
            entry.copy(item = entry.item.copy(item = entry.item.item.copy(title = title)))
        }
        check(entries.size == titles.size)
        val events = List(MESSAGES) { n ->
            val text = List(random.nextInt(1, 4)) { written(titles.random(random), random) + JOINS.random(random) }
            Breadcrumbs.Entry(LargeLibrary.NOW + n, "player", text.joinToString(""), n.toLong())
        }
        return library.copy(
            queue = QueueSnapshot(entries),
            events = events,
            titleFor = { _, title, _ -> if (title in titles) HIDDEN else title },
        )
    }

    private fun written(title: String, random: Random): String = when (random.nextInt(6)) {
        0 -> title
        1 -> title.uppercase(Locale.ROOT)
        2 -> title.lowercase(Locale.ROOT)
        3 -> title.replace('k', '\u212A').replace('s', '\u017F')
        4 -> title.replace('i', '\u0131').replace('I', '\u0130')
        // A whole letter: with half a pair left at its end, Java's own search can take what is not the title for it.
        else -> title.dropLast(if (title.last().isLowSurrogate()) 2 else 1)
    }

    private companion object {
        const val LIBRARIES = 6
        const val SMALL = 0.02
        const val MIDDLING = 0.2
        const val MOST_SHOWN = 3
        const val SEED = 349
        const val MESSAGES = 3_000
        const val HIDDEN = "Something happened"
        val JOINS = listOf("", " ", " by ", "\n", "\"", "\uD83C", "k", "\u0130")
        val TITLES = listOf(
            "garden river history",
            "garden river",
            "Stra\u00DFe nach Hause",
            "\u0130stanbul in winter",
            "to\u212Aens of kindness",
            "\u017Fecret island",
            "Dvo\u0159\u00E1k \u2014 New World",
            "\u03A3\u03AF\u03C3\u03C5\u03C6\u03BF\u03C2 rolls on",
            "\uD83C\uDFBE set point \uD83D\uDD25",
            "\uD801\uDC28\uD801\uDC29 Deseret talk",
            "a.b\\c \$1 (live) [x]",
            "\uFB03 ligature kiosk",
            "short",
        )
    }
}
