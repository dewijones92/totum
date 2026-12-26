package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.source.ChannelCredits
import com.dewijones92.totum.data.source.DefaultSourceLocator
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.player.ChannelCredit
import com.dewijones92.totum.innertube.player.ChannelCreditsResult
import com.dewijones92.totum.innertube.player.YouTubeChannelCredits
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.subscriptions.SourceFollowing
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GoToChannelAsksWhichChannelTest {

    private val daily = ChannelCredit("UCwWhs_6x42TyRM4Wstoq8HA", "The Daily Show")
    private val ronny = ChannelCredit("UC1111111111111111111111", "Ronny Chieng")
    private val third = ChannelCredit("UC2222222222222222222222", "Comedy Central")

    private class Lookup(var answer: ChannelCreditsResult) : YouTubeChannelCredits {
        var asked = 0

        override suspend fun creditsOf(videoId: String): ChannelCreditsResult {
            asked++
            return answer
        }
    }

    private val lookup = Lookup(ChannelCreditsResult.Success(listOf(daily, ronny, third)))
    private val chooser = ChannelChooser(ChannelCredits(lookup))

    private fun item(author: String) = MediaItem(
        id = MediaItemId("abcdefghijk"),
        sourceId = SourceId("ytfeed:SUBSCRIPTIONS"),
        title = "A collaboration",
        publishedAt = null,
        duration = null,
        author = author,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk"),
        sourceUrl = HttpUrl.of("https://www.youtube.com/channel/${daily.channelId}"),
    )

    private val refused = mutableListOf<RowRefusal>()

    private fun actions(scope: TestScope): MediaItemActions {
        val controller = FakePlaybackController()
        return MediaItemActions(
            queue = PlaybackQueue(
                controller = controller,
                launcher = VideoPlaybackLauncher(
                    VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                    controller,
                    FakeYouTubeWatchHistory(),
                    InMemoryPlayHistoryStore(),
                ),
                scope = scope.backgroundScope,
            ),
            openPlaylistPicker = {},
            locator = DefaultSourceLocator(FakePodcastRepository(), FakeYtDlpEngine()),
            scope = scope,
            mode = object : ListenMode {
                override val listening = false
                override fun choose(audio: Boolean) = Unit
            },
            ui = object : UiEffects {
                override fun announce(message: String) = Unit
                override fun couldNot(refusal: RowRefusal) {
                    refused += refusal
                }
                override fun expandPlayer() = Unit
            },
            channels = chooser,
        )
    }

    private fun TestScope.hostAnswering(pick: (ChannelChooser.Ask) -> Unit) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { chooser.asks.collect(pick) }
    }

    @Test
    fun `go to channel on a collaboration opens the channel that was picked, not the byline`() = runTest {
        val offered = mutableListOf<List<String>>()
        hostAnswering { ask ->
            offered += ask.channels.map { it.title }
            ask.pick(ask.channels[1])
        }
        val opened = mutableListOf<MediaSource>()

        actions(this).goToSource(item("The Daily Show and 2 more")) { opened += it }
        advanceUntilIdle()

        assertEquals(listOf(listOf("The Daily Show", "Ronny Chieng", "Comedy Central")), offered)
        assertEquals(
            "went to the byline's channel page (\"The Daily Show and 2 more\") instead of the one picked",
            listOf("Ronny Chieng"),
            opened.map { it.title },
        )
        assertEquals(ronny.channelId, (opened.single() as MediaSource.VideoChannel).channelUrl.value.takeLast(24))
    }

    @Test
    fun `a channel that cannot be found is said, and nothing opens`() = runTest {
        val nameless = item("The Daily Show").copy(sourceUrl = null)
        val opened = mutableListOf<MediaSource>()

        actions(this).goToSource(nameless) { opened += it }
        advanceUntilIdle()

        assertEquals(listOf<RowRefusal>(RowRefusal.NoSource(nameless)), refused)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun `a row with nothing to play says so however it is asked for`() = runTest {
        val empty = item("The Daily Show").copy(mediaUrl = null)
        val rows = actions(this)

        rows.peek(empty)
        rows.playNext(empty)
        rows.addToQueue(empty)
        advanceUntilIdle()

        assertEquals(List<RowRefusal>(3) { RowRefusal.NothingToPlay(empty) }, refused)
    }

    @Test
    fun `adding several says how many were left out, and nothing when none was`() = runTest {
        val whole = item("The Daily Show")
        val rows = actions(this)

        rows.queueAll(listOf(whole, whole.copy(mediaUrl = null)), next = false)
        rows.queueAll(listOf(whole), next = true)

        assertEquals(listOf<RowRefusal>(RowRefusal.LeftOut(1)), refused)
    }

    @Test
    fun `the first question asked on a phone is proved in the next report with what was offered and answered`() =
        runTest {
            FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())
            hostAnswering { ask -> ask.pick(ask.channels[1]) }

            actions(this).goToSource(item("The Daily Show and 2 more")) { }
            advanceUntilIdle()

            val proved = FirstUses.report().getValue("firstUses")
            assertTrue(proved, proved.startsWith("CHANNEL_CHOOSER_ASKED at "))
            assertTrue(proved, "purpose=GO offered=3" in proved)
            assertTrue(proved, "picked Ronny Chieng" in proved)
        }

    @Test
    fun `the first subscription made from the picked channel is proved in the next report`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())
        hostAnswering { ask -> ask.pick(ask.channels[1]) }
        val written = mutableListOf<Pair<String, Boolean>>()
        val following = SourceFollowing(
            setChannel = { channel, on ->
                written += channel.title to on
                true
            },
            podcasts = FakePodcastRepository(),
            locate = { null },
        )

        channelQuestion(following, this, chooser, { emptySet() }) { _, _ -> }(item("The Daily Show and 2 more")) { }
        advanceUntilIdle()

        assertEquals(listOf("Ronny Chieng" to true), written)
        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, "CHANNEL_SUBSCRIPTION_FROM_CHOICE at " in proved)
        assertTrue(proved, "picked Ronny Chieng, asked to subscribe" in proved)
        assertTrue(proved, "written to the account" in proved)
    }

    @Before
    fun noFirstUsesLeftOver() = FirstUses.resetForTest()

    @After
    fun tidyFirstUses() = FirstUses.resetForTest()

    @Test
    fun `dismissing the question goes nowhere`() = runTest {
        hostAnswering { it.dismiss() }
        val opened = mutableListOf<MediaSource>()

        actions(this).goToSource(item("The Daily Show and 2 more")) { opened += it }
        advanceUntilIdle()

        assertTrue("a dismissed question still opened ${opened.map { it.title }}", opened.isEmpty())
    }

    @Test
    fun `a channel with an ordinary name is not asked about`() = runTest {
        hostAnswering { error("asked which channel of a one-channel video") }
        val opened = mutableListOf<MediaSource>()

        actions(this).goToSource(item("The Daily Show")) { opened += it }
        advanceUntilIdle()

        assertEquals(0, lookup.asked)
        assertEquals(listOf("The Daily Show"), opened.map { it.title })
    }

    @Test
    fun `when YouTube cannot be asked it goes the way it always did`() = runTest {
        lookup.answer = ChannelCreditsResult.Failure("offline")
        hostAnswering { error("nothing to choose between") }
        val opened = mutableListOf<MediaSource>()

        actions(this).goToSource(item("The Daily Show and 2 more")) { opened += it }
        advanceUntilIdle()

        assertEquals(listOf("The Daily Show and 2 more"), opened.map { it.title })
    }
}
