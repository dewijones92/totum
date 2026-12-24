package com.dewijones92.totum.diagnostics

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.testing.LargeLibrary
import com.dewijones92.totum.database.PlaybackProgressEntity
import com.dewijones92.totum.database.RoomDownloadStore
import com.dewijones92.totum.database.RoomLocalPlaylistStore
import com.dewijones92.totum.database.RoomPlayHistoryStore
import com.dewijones92.totum.database.RoomPlaybackProgressStore
import com.dewijones92.totum.database.RoomQueueStore
import com.dewijones92.totum.database.RoomSourceGroupStore
import com.dewijones92.totum.database.RoomSubscriptionStore
import com.dewijones92.totum.database.TotumDatabase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.StatsCodec
import com.dewijones92.totum.stats.StatsLog
import com.dewijones92.totum.stats.UseKind
import com.dewijones92.totum.ui.ask.AskStatePorts
import com.dewijones92.totum.ui.ask.AskStateSource
import com.dewijones92.totum.ui.ask.PASSED_OVER_STATS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Instant

/** A made-up large library put into a real database file and real usage files, and read the way the app reads it. */
internal class LibraryOnDisk(private val context: Context, library: LargeLibrary, made: AppStateInputs) {

    private val database = Room.databaseBuilder(context, TotumDatabase::class.java, DATABASE).build()
    private val statsFolder = File(context.cacheDir, "state-reading-stats")
    private val queue = made.queue
    private val channels = made.channels
    private val settings = made.backup.settings

    private val feedStore = RoomSubscriptionStore(database.podcastDao(), RoomSubscriptionStore.SourceType.PODCAST)
    private val playlistStore = RoomLocalPlaylistStore(database.localPlaylistDao())
    private val historyStore = RoomPlayHistoryStore(database.playHistoryDao())
    private val groupStore = RoomSourceGroupStore(database.sourceGroupDao())
    private val downloadStore = RoomDownloadStore(database.downloadDao())
    private val statsLog = StatsLog(statsFolder, CoroutineScope(Dispatchers.IO))

    private val backups = BackupService(
        subscriptions = feedStore,
        playlists = playlistStore,
        queueStore = RoomQueueStore(database.queueDao()),
        progress = RoomPlaybackProgressStore(database.playbackProgressDao()),
        settings = object : BackupService.BackupSettings {
            override fun export() = settings
            override fun restore(values: Map<String, String>) = Unit
        },
        appVersion = made.appVersion,
        extras = BackupService.Extras(groups = groupStore, history = historyStore),
    )

    val source = AskStateSource(
        AskStatePorts(
            backup = { reading -> backups.create(includeQueue = false, reading) },
            queue = { queue },
            downloaded = { downloadStore.observeDownloaded().first() },
            records = { downloadStore.observeRecords().first() },
            locked = { emptySet() },
            stats = { take -> statsLog.each("a state", PASSED_OVER_STATS, take) },
            trail = { queue.entries.take(TRAIL).map { it.item } to TRAIL / 2 },
            channels = { channels },
            appVersion = made.appVersion,
            starredName = made.starredName,
            secrets = { library.secrets },
            hosts = { library.hosts },
        ),
    )

    suspend fun fill(made: AppStateInputs) {
        writeStats(made)
        database.withTransaction { write(made.backup, made.nowMs) }
        database.withTransaction {
            made.downloaded.forEach {
                downloadStore.put(it.playable, DownloadState.Downloaded(it.localPath, it.audioOnly), it.audioOnly)
            }
            made.records.forEach { downloadStore.put(it.item, it.state, audioOnly = false) }
        }
    }

    private suspend fun write(backup: Backup, nowMs: Long) {
        backup.subscriptions.forEach { entry ->
            val feed = MediaSource.PodcastFeed(SourceId(entry.id), entry.title, HttpUrl.of(entry.url))
            feedStore.saveSource(Subscription(feed, Instant.ofEpochMilli(entry.subscribedAtEpochMs ?: 0)), emptyList())
        }
        backup.progress.forEach {
            database.playbackProgressDao().upsert(
                PlaybackProgressEntity(it.itemId, it.positionMs, it.durationMs, nowMs, it.completedAtEpochMs),
            )
        }
        backup.playlists.forEach { playlist ->
            val id = playlistStore.create(playlist.name)
            playlist.items.mapNotNull { it.toPlayable() }.forEach { playlistStore.addItem(id, it) }
        }
        backup.history.take(HISTORY).mapNotNull { it.toPlayable() }.forEach { historyStore.record(it) }
        backup.groups.forEach { group ->
            val id = groupStore.create(group.name)
            group.sources.forEach {
                groupStore.toggleMember(id, MediaSource.VideoChannel(SourceId(it.id), it.title, HttpUrl.of(it.url)))
            }
        }
    }

    private fun writeStats(made: AppStateInputs) {
        val heard = made.listens.mapIndexed { n, listen ->
            StatEvent.Listen(
                at = listen.atMs,
                playId = "play-$n",
                itemId = listen.itemId,
                title = listen.title,
                author = listen.author,
                source = listen.source,
                kind = ListenKind.VIDEO,
                watched = listen.watched,
                heardMs = listen.heardMs,
                durationMs = listen.durationMs,
            )
        }
        val used = made.stats.mapIndexed { n, fact ->
            StatEvent.AppUse(fact.atMs, UseKind.entries[n % UseKind.entries.size], detail = fact.detail)
        }
        val looked = List(SCREENS) { StatEvent.PhoneScreen(made.nowMs - it * SCREEN_EVERY_MS, it % 2 == 0) }
        statsFolder.deleteRecursively()
        statsFolder.mkdirs()
        (heard + used + looked).sortedBy { it.at }.chunked(EVENTS_A_FILE).forEachIndexed { n, events ->
            File(statsFolder, "events-2026-0${n + 1}.jsonl")
                .writeText(events.joinToString("") { StatsCodec.line(it) + "\n" })
        }
    }

    fun close() {
        database.close()
        context.deleteDatabase(DATABASE)
        statsFolder.deleteRecursively()
    }

    private companion object {
        const val DATABASE = "state-reading-test.db"
        const val TRAIL = 60
        const val HISTORY = 50
        const val SCREENS = 2_000
        const val SCREEN_EVERY_MS = 60_000L
        const val EVENTS_A_FILE = 2_500
    }
}
