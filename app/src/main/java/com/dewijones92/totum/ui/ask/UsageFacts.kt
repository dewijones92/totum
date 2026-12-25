package com.dewijones92.totum.ui.ask

import com.dewijones92.totum.data.ask.state.AppStateBuilder
import com.dewijones92.totum.data.ask.state.ListenFact
import com.dewijones92.totum.data.ask.state.StatFact
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.StatsCodec
import com.dewijones92.totum.stats.counts
import java.util.PriorityQueue

/** Never in a state, and about half of all usage lines, so they are not even decoded for one. */
internal val PASSED_OVER_STATS: Set<String> = setOf("phone-screen")

/** The usage events a state shows, picked while they are read: only the newest of each kind are ever held. */
internal class UsageFacts {
    private val heard = Newest<ListenFact>(AppStateBuilder.MAX_LISTENS)
    private val used = mutableMapOf<String, Newest<StatFact>>()

    val listens: List<ListenFact> get() = heard.newestFirst()
    val listensInAll: Int get() = heard.offered
    val stats: List<StatFact> get() = used.values.flatMap { it.newestFirst() }
    val statsInAll: Int get() = used.values.sumOf { it.offered }

    fun take(event: StatEvent) {
        when (event) {
            is StatEvent.PhoneScreen -> Unit
            is StatEvent.Listen -> heard.offer(event.at) { listenFact(event) }
            else -> {
                val type = typeOf(event)
                used.getOrPut(type) { Newest(AppStateBuilder.MAX_OTHER_STATS_PER_TYPE) }
                    .offer(event.at) { statFact(event, type) }
            }
        }
    }

    private fun statFact(event: StatEvent, type: String): StatFact {
        val shared = if (event is StatEvent.PhoneUnlock) event.copy(firstApp = null) else event
        return StatFact(event.at, type, StatsCodec.line(shared))
    }

    private fun listenFact(listen: StatEvent.Listen) = ListenFact(
        atMs = listen.at,
        title = listen.title,
        author = listen.author,
        source = listen.source,
        album = listen.album,
        kind = listen.kind.name.lowercase(),
        watched = listen.watched,
        heardMs = listen.heardMs,
        durationMs = listen.durationMs,
        counted = listen.counts,
        itemId = listen.itemId,
    )

    private fun typeOf(event: StatEvent): String = when (event) {
        is StatEvent.Listen -> "listen"
        is StatEvent.ExsurgeAction -> "exsurge"
        is StatEvent.ExsurgeSwitch -> "exsurge-switch"
        is StatEvent.Nudge -> "nudge"
        is StatEvent.AlarmChange -> "alarm"
        is StatEvent.AppUse -> "use:${event.what.name.lowercase()}"
        is StatEvent.PhoneUnlock -> "phone-unlock"
        is StatEvent.PhoneScreen -> "phone-screen"
        is StatEvent.UnlockNudge -> "unlock-nudge"
        is StatEvent.PlayQuality -> "play-quality"
        is StatEvent.LinkWeak -> "link-weak"
        is StatEvent.TargetTime -> "target-time"
    }
}

/** Holds the [most] newest of what it is offered. Of two from one moment, the one offered first counts as newer. */
internal class Newest<T>(private val most: Int) {
    private class Kept<T>(val atMs: Long, val turn: Int, val what: T)

    private val newestLast = compareBy<Kept<T>> { it.atMs }.thenByDescending { it.turn }
    private val kept = PriorityQueue(newestLast)

    var offered = 0
        private set

    fun offer(atMs: Long, make: () -> T) {
        offered++
        if (kept.size == most) {
            if (atMs <= checkNotNull(kept.peek()).atMs) return
            kept.poll()
        }
        kept += Kept(atMs, offered, make())
    }

    fun newestFirst(): List<T> = kept.sortedWith(newestLast.reversed()).map { it.what }
}
