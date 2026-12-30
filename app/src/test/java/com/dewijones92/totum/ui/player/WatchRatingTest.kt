package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.VideoRating
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.comments.fake.FakeYouTubeComments
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.related.fake.FakeYouTubeRelated
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.tell.AccountChange
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchRatingTest {

    private val dispatcher = StandardTestDispatcher()
    private val actions = FakeYouTubeActions(ratings = mapOf("liked1" to VideoRating.LIKE))
    private val related = FakeYouTubeRelated()
    private val told = mutableListOf<Pair<AccountChange, String?>>()
    private lateinit var queue: PlaybackQueue

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.model(): Pair<WatchViewModel, CoroutineScope> {
        val work = CoroutineScope(coroutineContext + SupervisorJob())
        val controller = FakePlaybackController()
        val launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        )
        val account = YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(OAuthTokens(AccessToken("at"), RefreshToken("rt"), Long.MAX_VALUE)),
            nowEpochSeconds = { 0 },
        )
        queue = PlaybackQueue(controller = controller, launcher = launcher, scope = work)
        val vm = WatchViewModel(
            FakeYouTubeComments(),
            related,
            actions,
            account,
            launcher,
            queue,
            InMemoryAppPreferences(),
            refusals = { change, name -> told += change to name },
        )
        return vm to work
    }

    @Test
    fun `the like button shows a like the account already made`() = runTest(dispatcher) {
        val (vm, work) = model()

        vm.bind("liked1")
        advanceUntilIdle()

        assertEquals(VideoRating.LIKE, vm.rating.value)
        work.cancel()
    }

    @Test
    fun `a song playing as sound gets its like state and its related list, and comments wait`() = runTest(dispatcher) {
        val (vm, work) = model()

        vm.bind("liked1", withPage = false)
        advanceUntilIdle()

        assertEquals(VideoRating.LIKE, vm.rating.value)
        assertEquals("Related shows in Listen mode too", listOf("liked1"), related.requests)
        assertEquals(WatchViewModel.CommentsState.Loading, vm.comments.value)

        vm.bind("liked1")
        advanceUntilIdle()
        assertEquals("the picture arriving later does not fetch related again", listOf("liked1"), related.requests)
        work.cancel()
    }

    @Test
    fun `liking a song playing as sound likes it on the account`() = runTest(dispatcher) {
        val (vm, work) = model()
        vm.bind("song1", withPage = false)
        advanceUntilIdle()

        vm.toggleLike()
        advanceUntilIdle()

        assertEquals(listOf("song1" to VideoRating.LIKE), actions.ratingCalls)
        assertEquals(VideoRating.LIKE, vm.rating.value)
        work.cancel()
    }

    private fun playable(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "A made-up title",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `a rating YouTube does not take is taken back, and told with its name`() = runTest(dispatcher) {
        val (vm, work) = model()
        queue.playNow(playable("liked1"))
        vm.bind("liked1")
        advanceUntilIdle()
        actions.result = ActionResult.Failure("HTTP 500")

        vm.toggleLike()
        assertEquals("shown at once", VideoRating.NONE, vm.rating.value)
        advanceUntilIdle()
        assertEquals("and taken back", VideoRating.LIKE, vm.rating.value)
        vm.toggleDislike()
        advanceUntilIdle()

        val name = "A made-up title"
        assertEquals(VideoRating.LIKE, vm.rating.value)
        assertEquals(listOf(AccountChange.UNLIKE to name, AccountChange.DISLIKE to name), told)
        work.cancel()
    }

    @Test
    fun `an answer that comes for the video before does not change the one that is open`() = runTest(dispatcher) {
        val (vm, work) = model()
        vm.bind("first")
        advanceUntilIdle()
        actions.result = ActionResult.SignedOut

        vm.toggleLike()
        vm.bind("liked1")
        advanceUntilIdle()

        assertEquals(VideoRating.LIKE, vm.rating.value)
        assertEquals("it is still told", listOf<Pair<AccountChange, String?>>(AccountChange.LIKE to null), told)
        work.cancel()
    }

    @Test
    fun `Watch Later is read once, where its button is seen, and the first tap takes a saved video out`() =
        runTest(dispatcher) {
            val (vm, work) = model()
            actions.watchLater = mapOf("saved1" to true)
            vm.bind("saved1")
            advanceUntilIdle()
            assertEquals("no button, no call", emptyList<String>(), actions.watchLaterReads)
            assertEquals("and nothing is claimed", null, vm.watchLater.value.saved)

            vm.watchLaterSeen()
            vm.watchLaterSeen()
            advanceUntilIdle()
            assertEquals(listOf("saved1"), actions.watchLaterReads)
            assertEquals(true, vm.watchLater.value.saved)

            vm.toggleWatchLater()
            advanceUntilIdle()
            assertEquals(listOf("saved1" to false), actions.watchLaterCalls)
            assertEquals(false, vm.watchLater.value.saved)
            work.cancel()
        }

    @Test
    fun `Watch Later stays not known when YouTube does not say, and a refused save goes back to that`() =
        runTest(dispatcher) {
            val (vm, work) = model()
            vm.bind("song1")
            vm.watchLaterSeen()
            advanceUntilIdle()
            assertEquals(WatchLaterMark.UNKNOWN, vm.watchLater.value)

            actions.result = ActionResult.Failure("STATUS_FAILED")
            vm.toggleWatchLater()
            assertEquals(true, vm.watchLater.value.saved)
            advanceUntilIdle()

            assertEquals(WatchLaterMark.UNKNOWN, vm.watchLater.value)
            assertEquals(listOf<Pair<AccountChange, String?>>(AccountChange.SAVE_FOR_LATER to null), told)
            work.cancel()
        }

    @Test
    fun `two quick taps that are both refused go back to what the account holds`() = runTest(dispatcher) {
        val (vm, work) = model()
        actions.watchLater = mapOf("liked1" to false)
        vm.bind("liked1")
        vm.watchLaterSeen()
        advanceUntilIdle()
        actions.result = ActionResult.Failure("HTTP 500")

        vm.toggleWatchLater()
        vm.toggleWatchLater()
        vm.toggleLike()
        vm.toggleLike()
        advanceUntilIdle()

        assertEquals(WatchLaterMark.NOT_SAVED, vm.watchLater.value)
        assertEquals(VideoRating.LIKE, vm.rating.value)
        assertEquals("each is told", 4, told.size)
        work.cancel()
    }
}
