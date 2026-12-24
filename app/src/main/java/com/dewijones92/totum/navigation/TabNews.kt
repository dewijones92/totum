package com.dewijones92.totum.navigation

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.subscription.PublishedItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import java.time.Duration
import java.time.Instant

object TabNews {
    private val WINDOW: Duration = Duration.ofDays(60)

    /**
     * What the badge reads: ids and dates inside the window, never whole episodes (ADR 271). The window is worked out
     * each time somebody starts watching. It then slides on, so the questions below still ask against their own now.
     */
    fun recent(podcasts: PodcastRepository, now: () -> Instant = Instant::now): Flow<List<PublishedItem>> = flow {
        var said = false
        podcasts.observeEpisodesSince(now().minus(WINDOW)).collect { episodes ->
            if (!said) Diag.log("nav", "🆕 the Podcasts badge watches ${episodes.size} episode(s) from the last 60 days")
            said = true
            emit(episodes)
        }
    }

    fun recentIds(episodes: List<PublishedItem>, now: Instant): Set<String> =
        episodes.filter { it.counts(now) }.map { it.id.value }.toSet()

    fun newEpisodes(episodes: List<PublishedItem>, seenIds: Set<String>?, now: Instant): Int {
        if (seenIds == null) return 0
        return episodes.count { it.counts(now) && it.id.value !in seenIds }
    }

    fun badges(counts: Map<TopLevelDestination, Int>, selected: TopLevelDestination): Map<TopLevelDestination, Int> =
        counts.filter { (tab, count) -> tab != selected && count > 0 }

    // An audiobook's chapters are never news: they carry no date, so they are never read.
    private fun PublishedItem.counts(now: Instant): Boolean = publishedAt.isAfter(now.minus(WINDOW))
}

class TabSeenStore(context: Context) {
    private val prefs = context.getSharedPreferences("totum_tab_seen", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val seen: StateFlow<Map<TopLevelDestination, Set<String>>> = state.asStateFlow()

    fun markSeen(tab: TopLevelDestination, ids: Set<String>, why: String) {
        val before = state.value[tab]
        prefs.edit { putStringSet(key(tab), ids) }
        state.value = state.value + (tab to ids)
        val cleared = before?.let { (ids - it).size } ?: 0
        Diag.log("nav", "${tab.name} looked at ($why); ${ids.size} recent item(s) now seen, $cleared newly")
    }

    private fun read(): Map<TopLevelDestination, Set<String>> = TopLevelDestination.entries
        .mapNotNull { tab -> prefs.getStringSet(key(tab), null)?.let { tab to it.toSet() } }
        .toMap()

    private fun key(tab: TopLevelDestination) = "${tab.name}:ids"
}
