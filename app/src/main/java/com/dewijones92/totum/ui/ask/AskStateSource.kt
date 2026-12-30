package com.dewijones92.totum.ui.ask

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.state.AppStateBuilder
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.ask.state.AskStateWire
import com.dewijones92.totum.data.ask.state.BuiltState
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupSubscription
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.homeserver.DeviceLabelsBackup
import com.dewijones92.totum.stats.StatEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.util.UUID

data class AskStatePorts(
    val backup: suspend (reading: (String) -> Unit) -> Backup,
    val queue: suspend () -> QueueSnapshot,
    val downloaded: suspend () -> List<DownloadedMedia>,
    val records: suspend () -> List<DownloadRecord>,
    val locked: () -> Set<String>,
    val stats: suspend (take: (StatEvent) -> Unit) -> Unit,
    val trail: () -> Pair<List<PlayableItem>, Int>,
    val channels: suspend () -> List<BackupSubscription>,
    val appVersion: String,
    val starredName: String,
    val secrets: () -> List<String> = { emptyList() },
    val hosts: () -> List<String> = { emptyList() },
    val names: () -> List<String> = { emptyList() },
    val titleFor: (id: String, title: String, author: String?) -> String = { _, title, _ -> title },
    val downloadFacts: suspend () -> Map<MediaItemId, DownloadFacts> = { emptyMap() },
)

class AskStateSource(
    private val ports: AskStatePorts,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val sizeOf: (String) -> Long? = { path -> File(path).takeIf(File::isFile)?.length() },
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    class Snapshot(val id: String, val built: BuiltState, val packed: ByteArray, val tookMs: Long)

    private class Held(val items: Map<String, PlayableItem>, val lookedUpAtMs: Long?) {
        fun hasAll(ids: List<String>) = ids.all { it in items || canonicalItemId(it) in items }
    }

    @Volatile
    private var held = Held(emptyMap(), lookedUpAtMs = null)
    private val lookingUp = Mutex()

    suspend fun snapshot(): Snapshot = withContext(work) {
        val began = now()
        val inputs = inputs()
        val built = AppStateBuilder.build(inputs)
        val packed = AskStateWire.pack(built)
        held = Held(built.items, lookedUpAtMs = null)
        val took = now() - began
        Diag.log(
            "ask",
            "state packed in ${took}ms: ${packed.size} bytes gzipped, " +
                "counts ${built.counts}, ${built.droppedKeys} secret key(s) dropped, " +
                "${built.redactedValues} value(s) redacted, ${built.items.size} item ids resolvable",
        )
        Snapshot("ask-${UUID.randomUUID()}", built, packed, took)
    }

    suspend fun resolve(ids: List<String>): List<PlayableItem> {
        val known = held.takeIf { it.hasAll(ids) }?.items ?: lookingUp.withLock { itemsFor(ids) }
        val found = ids.mapNotNull { known[it] ?: known[canonicalItemId(it)] }
        Diag.log("ask", "app card: ${found.size} of ${ids.size} item id(s) found on this phone")
        return found
    }

    private suspend fun itemsFor(ids: List<String>): Map<String, PlayableItem> {
        val last = held
        val began = now()
        val justLookedUp = last.lookedUpAtMs?.let { began - it in 0 until LOOKED_UP_FOR_MS } == true
        if (justLookedUp || last.hasAll(ids)) return last.items
        val items = withContext(work) { AppStateBuilder.build(inputs()).items }
        held = Held(items, lookedUpAtMs = now())
        Diag.log("ask", "app cards: this phone's ${items.size} item id(s) gathered afresh in ${now() - began}ms")
        return items
    }

    /** Everything a state is made of. [reading] is told the name of each list before it is read. */
    suspend fun inputs(reading: (String) -> Unit = {}): AppStateInputs {
        reading("events")
        val (items, position) = ports.trail()
        val events = Breadcrumbs.snapshot()
        reading("stats")
        val usage = UsageFacts()
        ports.stats(usage::take)
        val backup = ports.backup(reading).let { it.copy(settings = it.settings - DeviceLabelsBackup.KEY) }
        reading("queue")
        val queue = ports.queue()
        reading("downloads")
        val downloaded = ports.downloaded()
        val records = ports.records().filterNot { it.state is DownloadState.Downloaded }
        reading("channels")
        val channels = ports.channels()
        return AppStateInputs(
            backup = backup,
            queue = queue,
            downloaded = downloaded,
            records = records,
            locked = ports.locked(),
            listens = usage.listens,
            stats = usage.stats,
            listensInAll = usage.listensInAll,
            statsInAll = usage.statsInAll,
            trail = items,
            trailCursor = position,
            events = events,
            channels = channels,
            starredName = ports.starredName,
            appVersion = ports.appVersion,
            nowMs = now(),
            zone = zone(),
            sizeOf = sizeOf,
            secrets = ports.secrets(),
            hosts = ports.hosts(),
            names = ports.names(),
            titleFor = ports.titleFor,
            downloadFacts = ports.downloadFacts(),
        )
    }

    private companion object {
        const val LOOKED_UP_FOR_MS = 60_000L
    }
}
