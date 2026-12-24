package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.OfflineStanding
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.asMember
import com.dewijones92.totum.domain.offlineCountOf
import com.dewijones92.totum.domain.offlineStanding
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.settings.DownloadPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class CollectionDownloads(
    private val downloads: DownloadManager,
    private val episodes: EpisodeDownloads,
    private val chooser: DownloadChooser,
    private val scope: CoroutineScope,
    private val operations: Operations? = null,
    private val finding: (String) -> String = { it },
) {
    data class Found(val items: List<PlayableItem>, val whole: Boolean = true)

    data class Confirm(
        val title: String,
        val items: List<PlayableItem>,
        val how: DownloadChooser.Settled,
        val whole: WholeList,
    ) {
        val songsOnly: Boolean get() = items.all { it.isSong }
        val goesHome: Boolean get() = how.place == DownloadPlace.HOME
    }

    data class NothingToFetch(val title: String, val whole: WholeList)

    private val _confirming = MutableStateFlow<Confirm?>(null)
    val confirming: StateFlow<Confirm?> = _confirming.asStateFlow()

    private val _nothing = MutableSharedFlow<NothingToFetch>(extraBufferCapacity = NOTICES_HELD)
    val nothingToFetch: SharedFlow<NothingToFetch> = _nothing.asSharedFlow()

    private val gathering: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun ask(title: String, from: String, items: List<PlayableItem>) = ask(title, from) { Found(items) }

    fun ask(title: String, from: String, gather: suspend (onFound: (Int) -> Unit) -> Found) {
        val key = "collection:$from:$title"
        if (!gathering.add(key)) {
            Diag.log(TAG, "download all of \"$title\" from $from: already being gathered; a second tap ignored")
            return
        }
        scope.launch {
            try {
                var found = Found(emptyList(), whole = false)
                operations.tracking(key, OperationKind.TASK, finding(title)) { progress ->
                    val got = gather { count -> progress?.report(found = count) }
                    found = got
                    if (got.items.isEmpty()) OperationEnd.Nothing else OperationEnd.Done(got.items.size, !got.whole)
                }
                offer(title, from, found)
            } finally {
                gathering.remove(key)
            }
        }
    }

    private suspend fun offer(title: String, from: String, found: Found) {
        val states = downloads.observeDownloads().first()
        val items = found.items.distinctBy { it.item.id }
        val offline = offlineCountOf(items.map { it.asMember }, states)
        val missing = items.filter { item ->
            val member = item.asMember
            offlineStanding(member.id, states[member.id], member.fetchable) == OfflineStanding.MISSING
        }
        val whole = WholeList(offline, cutShort = !found.whole)
        val how = chooser.settledFor(missing)
        Diag.log(
            TAG,
            "dewidebug download all of \"$title\" from $from: ${offline.total} in all, ${offline.downloaded} on the " +
                "phone, ${offline.inProgress} in progress, ${missing.size} to ask for [listed twice=" +
                "${found.items.size - items.size}, cannot be fetched=${offline.cannot}, whole list=${found.whole}, " +
                "how=${how?.let { "${it.choice.stored} ${it.place}" } ?: "ask"}]",
        )
        when {
            missing.isEmpty() -> _nothing.emit(NothingToFetch(title, whole))
            how == null -> episodes.ask(title, missing, whole = whole)
            else -> _confirming.value = Confirm(title, missing, how, whole)
        }
    }

    fun confirm(ask: Confirm) {
        _confirming.value = null
        episodes.start(
            EpisodeDownloads.Ask(ask.title, ask.items),
            ask.items.mapTo(mutableSetOf()) { it.item.id },
            ask.how.choice,
            ask.how.place,
        )
    }

    fun dismiss() {
        _confirming.value?.let { Diag.log(TAG, "download all of \"${it.title}\": said no") }
        _confirming.value = null
    }

    private companion object {
        const val TAG = "download"
        const val NOTICES_HELD = 8
    }
}

data class WholeList(val offline: OfflineCount, val cutShort: Boolean = false)
