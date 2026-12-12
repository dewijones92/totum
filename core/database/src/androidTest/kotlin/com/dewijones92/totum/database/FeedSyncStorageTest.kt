package com.dewijones92.totum.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FeedValidators
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.subscription.FeedSync
import com.dewijones92.totum.data.subscription.KnownChapters
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

class FeedSyncStorageTest {

    private companion object {
        const val NAME = "feed-sync-test.db"
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var db: TotumDatabase? = null

    private val source = MediaSource.PodcastFeed(
        id = SourceId("feed-1"),
        title = "A podcast",
        feedUrl = HttpUrl.of("https://example.com/feed.xml"),
    )
    private val sub = Subscription(source, subscribedAt = Instant.parse("2026-12-01T00:00:00Z"))
    private val withFile = FakePodcastRepository.sampleEpisode(source.id).copy(
        id = MediaItemId("with-file"),
        chapters = listOf(Chapter(0.seconds, "Intro"), Chapter(60.seconds, "Main")),
    )
    private val without = FakePodcastRepository.sampleEpisode(source.id).copy(id = MediaItemId("without"))

    @After
    fun cleanUp() {
        db?.close()
        context.deleteDatabase(NAME)
    }

    private fun open(): TotumDatabase =
        Room.databaseBuilder(context, TotumDatabase::class.java, NAME)
            .apply { TotumDatabase.MIGRATIONS.forEach { addMigrations(it) } }
            .allowMainThreadQueries()
            .build()
            .also { db = it }

    private fun TotumDatabase.podcasts() =
        RoomSubscriptionStore(podcastDao(), RoomSubscriptionStore.SourceType.PODCAST)

    @Test
    fun theValidatorsAndTheGenerationComeBackAsSaved() = runBlocking {
        context.deleteDatabase(NAME)
        val store = open().podcasts()
        val sync = FeedSync(FeedValidators("\"abc\"", "Mon, 07 Dec 2026 10:00:00 GMT"), generation = 1)

        store.saveSource(sub, listOf(without), sync)

        assertEquals(sync, store.feedSync(source.id))
    }

    @Test
    fun savingWithoutASyncClearsTheOldOneSoTheNextRefreshReadsInFull() = runBlocking {
        context.deleteDatabase(NAME)
        val store = open().podcasts()
        store.saveSource(sub, listOf(without), FeedSync(FeedValidators("\"abc\"", null), generation = 1))

        store.saveSource(sub, listOf(without))

        assertEquals(FeedSync.NONE, store.feedSync(source.id))
    }

    @Test
    fun aFeedNeverSavedHasNoSync() = runBlocking {
        context.deleteDatabase(NAME)
        assertEquals(FeedSync.NONE, open().podcasts().feedSync(SourceId("nothing-here")))
    }

    @Test
    fun theChapterFileAnEpisodeCameFromIsKeptWithItsChaptersAndOnlyForThoseEpisodes() = runBlocking {
        context.deleteDatabase(NAME)
        val store = open().podcasts()
        val sync = FeedSync(chapterUrls = mapOf(withFile.id to "https://c.example.com/with-file.json"))

        store.saveSource(sub, listOf(withFile, without), sync)

        val known = store.knownChapters(source.id)
        assertEquals(setOf(withFile.id), known.keys)
        assertEquals(
            KnownChapters("https://c.example.com/with-file.json", withFile.chapters),
            known.getValue(withFile.id),
        )
        assertEquals(listOf(withFile, without).toSet(), store.observeItems().first().toSet())
    }

    @Test
    fun savingAgainWithoutTheChapterUrlsForgetsThemSoTheFileIsFetchedAgain() = runBlocking {
        context.deleteDatabase(NAME)
        val store = open().podcasts()
        val sync = FeedSync(chapterUrls = mapOf(withFile.id to "https://c.example.com/a.json"))
        store.saveSource(sub, listOf(withFile), sync)

        store.saveSource(sub, listOf(withFile))

        assertTrue(store.knownChapters(source.id).isEmpty())
    }

    @Test
    fun aDatabaseFromBeforeTheColumnsMigratesWithNoSyncAndNoKnownChapters() = runBlocking {
        context.deleteDatabase(NAME)
        val fresh = open()
        fresh.podcasts().saveSource(sub, listOf(withFile), FeedSync(FeedValidators("\"abc\"", null), 1))
        fresh.openHelper.writableDatabase.rollBackTo(31)
        fresh.close()
        db = null

        val store = open().podcasts()

        assertEquals(FeedSync.NONE, store.feedSync(source.id))
        assertTrue(store.knownChapters(source.id).isEmpty())
        assertEquals(listOf(withFile), store.observeItems().first())
        assertEquals(listOf(sub), store.observeSubscriptions().first())
    }
}
