package com.dewijones92.totum.data.testing

import com.dewijones92.totum.common.testing.EveryRuleRedactor
import com.dewijones92.totum.data.ask.state.AppState
import com.dewijones92.totum.data.ask.state.AppStateBuilder
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.ask.state.ItemRow
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.BackupSubscription
import com.dewijones92.totum.data.backup.toBackup

/** What ADR 266 rewrote in the gathering of a state's rows, worked out as it was before: each answer from the start. */
public class PlainGathering(private val inputs: AppStateInputs) {

    private val prose = EveryRuleRedactor(inputs.secrets, inputs.hosts, names = inputs.names)
    private val groups: List<Pair<String, List<String>>> =
        inputs.backup.groups.map { it.name to it.sources.map(BackupSubscription::id) }
    private val hiddenTitles: Map<String, String> = buildMap {
        fun show(id: String, title: String, author: String?) {
            val shown = inputs.titleFor(id, title, author)
            if (shown != title) put(title, shown)
        }
        val listed = inputs.queue.entries.map { it.item.toBackup() } + inputs.backup.history +
            inputs.backup.playlists.flatMap { it.items }
        listed.forEach { show(it.itemId, it.title, it.author) }
        inputs.downloaded.forEach { show(it.item.id.value, it.item.title, it.item.author) }
        inputs.records.forEach { show(it.item.item.id.value, it.item.item.title, it.item.item.author) }
        inputs.listens.sortedByDescending { it.atMs }.forEach { show(it.itemId, it.title, it.author) }
        inputs.trail.map { it.toBackup() }.forEach { show(it.itemId, it.title, it.author) }
    }

    public fun sourceGroups(item: BackupItem): List<String> = groups.filter { (_, ids) ->
        ids.any { id -> id == item.sourceId || (item.sourceUrl?.contains(id.substringAfterLast(':')) == true) }
    }.map { it.first }

    public fun shownText(text: String): String = prose.redact(
        hiddenTitles.entries.filter { it.key.length >= MIN_HIDDEN_TITLE }.sortedByDescending { it.key.length }
            .fold(text) { acc, (real, safe) -> acc.replace(real, safe, ignoreCase = true) },
    )

    public fun over(state: AppState): AppState {
        val details = inputs.stats.associate { it.atMs to it.detail }
        check(details.size == inputs.stats.size) { "two usage events share a time, so their rows cannot be told apart" }
        val queued = inputs.queue.entries.map { it.item.toBackup() }
        return state.copy(
            queue = state.queue.copy(items = grouped(state.queue.items, queued)),
            history = grouped(state.history, inputs.backup.history),
            playlists = state.playlists.pairedWith(inputs.backup.playlists) { row, playlist ->
                row.copy(items = grouped(row.items, playlist.items))
            },
            trail = state.trail.copy(items = grouped(state.trail.items, inputs.trail.map { it.toBackup() })),
            otherStats = state.otherStats.map { it.copy(detail = shownText(details.getValue(it.atMs))) },
            events = state.events.pairedWith(inputs.events.takeLast(AppStateBuilder.MAX_EVENTS)) { row, event ->
                row.copy(message = shownText(event.message))
            },
        )
    }

    private fun grouped(rows: List<ItemRow>, items: List<BackupItem>): List<ItemRow> =
        rows.pairedWith(items) { row, item -> row.copy(sourceGroups = sourceGroups(item)) }

    private fun <A, B> List<A>.pairedWith(others: List<B>, join: (A, B) -> A): List<A> {
        check(size == others.size) { "$size rows for ${others.size} things" }
        return zip(others, join)
    }

    private companion object {
        const val MIN_HIDDEN_TITLE = 6
    }
}
