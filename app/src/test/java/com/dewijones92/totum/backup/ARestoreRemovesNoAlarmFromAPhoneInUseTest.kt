package com.dewijones92.totum.backup

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.dailyalarms.DailyAlarm
import com.dewijones92.totum.dailyalarms.DailyAlarmController
import com.dewijones92.totum.dailyalarms.InMemoryDailyAlarmStore
import com.dewijones92.totum.dailyalarms.NoDailyAlarmPorts
import com.dewijones92.totum.dailyalarms.hasOnlyUntouchedReadyMade
import com.dewijones92.totum.dailyalarms.restoredOnANewPhone
import com.dewijones92.totum.dailyalarms.withDailyAlarms
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant

class ARestoreRemovesNoAlarmFromAPhoneInUseTest {

    private fun played(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("src"),
            "Item $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://cdn.example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private class Phone {
        val history = InMemoryPlayHistoryStore()
        val playlists = InMemoryLocalPlaylistStore()
        val subscriptions = InMemorySubscriptionStore()
        val places = InMemoryPlaybackProgressStore()
        private val store = InMemoryDailyAlarmStore(alarms = emptyList())
        val alarms = started()

        private fun started() = DailyAlarmController(store, NoDailyAlarmPorts, seeds = listOf(DailyAlarm.FRIDGE))

        fun idsAfterARestart() = started().view.value.alarms.map { it.id }

        val backups = BackupService(
            subscriptions = subscriptions,
            playlists = playlists,
            queueStore = InMemoryQueueStore(),
            progress = places,
            settings = object : BackupService.BackupSettings {
                override fun export() = emptyMap<String, String>()
                override fun restore(values: Map<String, String>) = Unit
            }.withDailyAlarms(alarms),
            appVersion = "test",
            extras = BackupService.Extras(
                history = history,
                alarmsUntouched = alarms::hasOnlyUntouchedReadyMade,
                restoredOnANewPhone = alarms::restoredOnANewPhone,
            ),
        )
    }

    /** From a phone in use on which every alarm was deleted. */
    private suspend fun backupWithNoAlarms() = Phone().run {
        alarms.view.value.alarms.forEach { alarms.remove(it.id, "page") }
        history.record(played("a"))
        playlists.create("Walks")
        backups.create()
    }

    @Test
    fun `a phone on which something was played keeps its untouched reminder and Pick up time`() = runTest {
        val phone = Phone()
        phone.history.record(played("b"))
        val before = phone.alarms.view.value.alarms

        phone.backups.restore(backupWithNoAlarms())

        assertEquals(before, phone.alarms.view.value.alarms)
        assertEquals(listOf("pickup", "fridge"), phone.idsAfterARestart())
    }

    @Test
    fun `so does a phone with a playlist and nothing played`() = runTest {
        val phone = Phone()
        phone.playlists.create("Mine")

        phone.backups.restore(backupWithNoAlarms())

        assertEquals(listOf("pickup", "fridge"), phone.idsAfterARestart())
    }

    @Test
    fun `a phone in use whose history was cleared keeps them, by any other sign of use`() = runTest {
        val feed = MediaSource.PodcastFeed(SourceId("feed"), "Feed", HttpUrl.of("https://example.com/rss"))
        val signs: Map<String, suspend (Phone) -> Unit> = mapOf(
            "a podcast followed" to { it.subscriptions.saveSource(Subscription(feed, Instant.EPOCH), emptyList()) },
            "a place saved" to { it.places.restore(MediaItemId("b"), PlayState.InProgress(60_000, null), 1) },
            "a star" to {
                it.playlists.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
                it.playlists.addItem(STARRED_PLAYLIST, played("b"))
            },
            "a ready-made alarm switched on" to { phone ->
                phone.alarms.update("page") { all -> all.map { it.copy(enabled = true) } }
            },
            "an alarm of its own" to { phone ->
                phone.alarms.update("page") { it + DailyAlarm(id = "bins", label = "Bins", enabled = true) }
            },
        )

        signs.forEach { (sign, use) ->
            val phone = Phone()
            use(phone)

            val before = phone.alarms.view.value.alarms
            assertEquals(sign, listOf("pickup", "fridge"), before.map { it.id }.take(2))

            phone.backups.restore(backupWithNoAlarms())

            assertEquals(sign, before, phone.alarms.view.value.alarms)
            assertEquals("$sign, after a restart", before.map { it.id }, phone.idsAfterARestart())
        }
    }

    @Test
    fun `deleting one ready-made alarm is a sign of use, so the other one stays`() = runTest {
        val phone = Phone()
        phone.alarms.remove("pickup", "page")

        phone.backups.restore(backupWithNoAlarms())

        assertEquals(listOf(DailyAlarm.FRIDGE), phone.alarms.view.value.alarms)
        assertEquals(listOf("fridge"), phone.idsAfterARestart())
    }

    @Test
    fun `a new phone stays without alarms, though the same restore fills its history and playlists`() = runTest {
        val phone = Phone()

        phone.backups.restore(backupWithNoAlarms())

        assertFalse("the restore wrote history and playlists", phone.backups.isANewPhone())
        assertEquals(emptyList<DailyAlarm>(), phone.alarms.view.value.alarms)
        assertEquals("nor after a restart", emptyList<String>(), phone.idsAfterARestart())
    }

    @Test
    fun `a second restore of the same backup finds a phone in use and takes nothing away`() = runTest {
        val phone = Phone()
        val backup = backupWithNoAlarms()
        phone.backups.restore(backup)
        phone.alarms.update("page") { listOf(DailyAlarm.FRIDGE) }

        phone.backups.restore(backup)

        assertEquals(listOf(DailyAlarm.FRIDGE), phone.alarms.view.value.alarms)
    }
}
