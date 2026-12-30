package com.dewijones92.totum.ui.player

import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.innertube.comments.CommentsResult
import com.dewijones92.totum.innertube.comments.RepliesResult
import com.dewijones92.totum.innertube.comments.YouTubeComments
import com.dewijones92.totum.innertube.comments.fake.FakeYouTubeComments
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.related.fake.FakeYouTubeRelated
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.ui.common.LinkSpan
import com.dewijones92.totum.ui.common.linkSpans
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.RepliesState
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchCommentsTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun comment(
        id: String,
        author: String = "Rowan Vale",
        text: String = "Thoughtful note at 1:23",
        replyCount: Int = 0,
        replyToken: String? = null,
    ) = Comment(
        id = id,
        author = author,
        authorAvatarUrl = null,
        text = text,
        publishedTime = "2 days ago",
        likeCount = "12",
        replyCount = replyCount,
        isCreator = false,
        isVerified = false,
        replyToken = replyToken,
    )

    private fun TestScope.viewModel(source: YouTubeComments): Pair<WatchViewModel, CoroutineScope> {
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
        val vm = WatchViewModel(
            source,
            FakeYouTubeRelated(),
            FakeYouTubeActions(),
            account,
            launcher,
            PlaybackQueue(controller = controller, launcher = launcher, scope = work),
            InMemoryAppPreferences(),
        )
        return vm to work
    }

    @Test
    fun `pagination appends deduplicated comments and retries after a page error`() = runTest(dispatcher) {
        val source = FakeYouTubeComments(
            result = CommentsResult.Success(
                comments = listOf(comment("c1"), comment("c2")),
                continuation = "page-2",
                totalCountText = "42",
            ),
            pages = mutableMapOf(
                "page-2" to CommentsResult.Failure("timeout"),
            ),
        )
        val (vm, work) = viewModel(source)

        vm.bind("vid-1")
        advanceUntilIdle()

        val initial = vm.comments.value as CommentsState.Loaded
        assertEquals(listOf("c1", "c2"), initial.comments.map { it.id })
        assertEquals("page-2", initial.moreToken)
        assertEquals("42", initial.totalCountText)

        vm.loadMoreComments()
        advanceUntilIdle()
        val afterError = vm.comments.value as CommentsState.Loaded
        assertTrue(afterError.loadMoreError)
        assertFalse(afterError.loadingMore)
        assertEquals(listOf("c1", "c2"), afterError.comments.map { it.id })

        source.pages["page-2"] = CommentsResult.Success(
            comments = listOf(comment("c2"), comment("c3"), comment("c3")),
            continuation = null,
        )
        vm.loadMoreComments()
        advanceUntilIdle()

        val afterRetry = vm.comments.value as CommentsState.Loaded
        assertFalse(afterRetry.loadMoreError)
        assertEquals(listOf("c1", "c2", "c3"), afterRetry.comments.map { it.id })
        assertNull(afterRetry.moreToken)
        work.cancel()
    }

    @Test
    fun `switching between top and newest uses sort tokens and caches each sort`() = runTest(dispatcher) {
        val source = FakeYouTubeComments(
            result = CommentsResult.Success(
                comments = listOf(comment("top-1")),
                sortTokens = mapOf(CommentSort.TOP to "tok-top", CommentSort.NEWEST to "tok-newest"),
                totalCountText = "120",
            ),
            pages = mutableMapOf(
                "tok-newest" to CommentsResult.Success(
                    comments = listOf(comment("new-1"), comment("new-2")),
                    continuation = "newest-page-2",
                ),
            ),
        )
        val (vm, work) = viewModel(source)

        vm.bind("vid-sort")
        advanceUntilIdle()
        val topState = vm.comments.value as CommentsState.Loaded
        assertEquals(setOf(CommentSort.TOP, CommentSort.NEWEST), topState.availableSorts)
        assertEquals(CommentSort.TOP, topState.sort)

        vm.selectCommentSort(CommentSort.NEWEST)
        advanceUntilIdle()
        val newestState = vm.comments.value as CommentsState.Loaded
        assertEquals(CommentSort.NEWEST, newestState.sort)
        assertEquals(listOf("new-1", "new-2"), newestState.comments.map { it.id })
        assertEquals("120", newestState.totalCountText)
        assertEquals(listOf("tok-newest"), source.pageRequests)

        vm.selectCommentSort(CommentSort.TOP)
        advanceUntilIdle()
        val backToTop = vm.comments.value as CommentsState.Loaded
        assertEquals(CommentSort.TOP, backToTop.sort)
        assertEquals(listOf("top-1"), backToTop.comments.map { it.id })
        assertEquals(listOf("tok-newest"), source.pageRequests)
        work.cancel()
    }

    @Test
    fun `sort failure keeps chips visible and recovers on retry`() = runTest(dispatcher) {
        val source = FakeYouTubeComments(
            result = CommentsResult.Success(
                comments = listOf(comment("top-1")),
                sortTokens = mapOf(CommentSort.TOP to "tok-top", CommentSort.NEWEST to "tok-newest"),
            ),
            pages = mutableMapOf("tok-newest" to CommentsResult.Failure("503")),
        )
        val (vm, work) = viewModel(source)

        vm.bind("vid-sort-err")
        advanceUntilIdle()
        vm.selectCommentSort(CommentSort.NEWEST)
        advanceUntilIdle()

        val failed = vm.comments.value as CommentsState.Loaded
        assertTrue(failed.sortError)
        assertEquals(CommentSort.NEWEST, failed.sort)
        assertEquals(setOf(CommentSort.TOP, CommentSort.NEWEST), failed.availableSorts)

        source.pages["tok-newest"] = CommentsResult.Success(comments = listOf(comment("new-1")))
        vm.retryComments()
        advanceUntilIdle()

        val recovered = vm.comments.value as CommentsState.Loaded
        assertFalse(recovered.sortError)
        assertEquals(listOf("new-1"), recovered.comments.map { it.id })
        work.cancel()
    }

    @Test
    fun `replies expand, paginate without duplicates, retry on failure, and re-expand from cache`() =
        runTest(dispatcher) {
            val parent = comment("c1", replyCount = 3, replyToken = "rep-1")
            val source = FakeYouTubeComments(
                result = CommentsResult.Success(comments = listOf(parent)),
                repliesByToken = mutableMapOf(
                    "rep-1" to RepliesResult.Failure("offline"),
                ),
            )
            val (vm, work) = viewModel(source)

            vm.bind("vid-rep")
            advanceUntilIdle()

            vm.toggleReplies(parent)
            advanceUntilIdle()
            assertEquals(RepliesState.Error, vm.replies.value["c1"])

            source.repliesByToken["rep-1"] = RepliesResult.Success(
                replies = listOf(comment("r1", author = "Bramwell Oaks")),
                continuation = "rep-2",
            )
            source.repliesByToken["rep-2"] = RepliesResult.Failure("blip")
            vm.retryReplies(parent)
            advanceUntilIdle()

            val firstPage = vm.replies.value["c1"] as RepliesState.Loaded
            assertEquals(listOf("r1"), firstPage.replies.map { it.id })
            assertEquals("rep-2", firstPage.moreToken)

            vm.loadMoreReplies("c1")
            advanceUntilIdle()
            val moreErr = vm.replies.value["c1"] as RepliesState.Loaded
            assertTrue(moreErr.loadMoreError)

            source.repliesByToken["rep-2"] = RepliesResult.Success(
                replies = listOf(comment("r1"), comment("r2", author = "Maren Finch")),
                continuation = null,
            )
            vm.loadMoreReplies("c1")
            advanceUntilIdle()
            val secondPage = vm.replies.value["c1"] as RepliesState.Loaded
            assertEquals(listOf("r1", "r2"), secondPage.replies.map { it.id })
            assertNull(secondPage.moreToken)
            val callsBeforeCollapse = source.replyRequests.size

            vm.toggleReplies(parent)
            assertFalse(vm.replies.value.containsKey("c1"))

            vm.toggleReplies(parent)
            val restored = vm.replies.value["c1"] as RepliesState.Loaded
            assertEquals(listOf("r1", "r2"), restored.replies.map { it.id })
            assertEquals(callsBeforeCollapse, source.replyRequests.size)
            work.cancel()
        }

    @Test
    fun `switching videos and returning restores cached comments, sort choice, and expanded replies`() =
        runTest(dispatcher) {
            val c1 = comment("a-new-1", replyCount = 1, replyToken = "rep-a")
            val source = FakeYouTubeComments(
                resultsByVideo = mutableMapOf(
                    "vid-A" to CommentsResult.Success(
                        comments = listOf(comment("a-top-1")),
                        sortTokens = mapOf(CommentSort.TOP to "a-top", CommentSort.NEWEST to "a-new"),
                    ),
                    "vid-B" to CommentsResult.Disabled,
                ),
                pages = mutableMapOf(
                    "a-new" to CommentsResult.Success(comments = listOf(c1)),
                ),
                repliesByToken = mutableMapOf(
                    "rep-a" to RepliesResult.Success(listOf(comment("a-rep-1")), null),
                ),
            )
            val (vm, work) = viewModel(source)

            vm.bind("vid-A")
            advanceUntilIdle()
            vm.selectCommentSort(CommentSort.NEWEST)
            advanceUntilIdle()
            vm.toggleReplies(c1)
            advanceUntilIdle()

            vm.bind("vid-B")
            advanceUntilIdle()
            assertEquals(CommentsState.Disabled, vm.comments.value)
            assertTrue(vm.replies.value.isEmpty())

            vm.bind("vid-A")
            advanceUntilIdle()
            val restored = vm.comments.value as CommentsState.Loaded
            assertEquals(CommentSort.NEWEST, restored.sort)
            assertEquals(listOf("a-new-1"), restored.comments.map { it.id })
            val restoredReplies = vm.replies.value["a-new-1"] as RepliesState.Loaded
            assertEquals(listOf("a-rep-1"), restoredReplies.replies.map { it.id })
            assertEquals(listOf("vid-A", "vid-B"), source.videoRequests)
            work.cancel()
        }

    @Test
    fun `initial failure retries cleanly and disabled stays distinct from empty`() = runTest(dispatcher) {
        val source = FakeYouTubeComments(
            resultsByVideo = mutableMapOf(
                "vid-fail" to CommentsResult.Failure("network"),
                "vid-empty" to CommentsResult.Success(emptyList()),
                "vid-off" to CommentsResult.Disabled,
            ),
        )
        val (vm, work) = viewModel(source)

        vm.bind("vid-fail")
        advanceUntilIdle()
        assertEquals(CommentsState.Error, vm.comments.value)

        source.resultsByVideo["vid-fail"] = CommentsResult.Success(listOf(comment("ok-1")))
        vm.retryComments()
        advanceUntilIdle()
        assertEquals(listOf("ok-1"), (vm.comments.value as CommentsState.Loaded).comments.map { it.id })

        vm.bind("vid-empty")
        advanceUntilIdle()
        assertTrue((vm.comments.value as CommentsState.Loaded).comments.isEmpty())

        vm.bind("vid-off")
        advanceUntilIdle()
        assertEquals(CommentsState.Disabled, vm.comments.value)
        work.cancel()
    }

    private class SlowComments(private val answers: FakeYouTubeComments) : YouTubeComments {
        val held = mutableMapOf<String, CompletableDeferred<Unit>>()
        val givenUp = mutableListOf<String>()

        fun hold(what: String) = CompletableDeferred<Unit>().also { held[what] = it }

        private suspend fun waitFor(what: String) {
            val gate = held[what] ?: return
            try {
                gate.await()
            } catch (e: CancellationException) {
                givenUp += what
                throw e
            }
        }

        override suspend fun forVideo(videoId: String) = answers.forVideo(videoId).also { waitFor(videoId) }
        override suspend fun page(token: String) = answers.page(token).also { waitFor(token) }
        override suspend fun repliesFor(token: String) = answers.repliesFor(token).also { waitFor(token) }
    }

    private fun bothSorts() = FakeYouTubeComments(
        result = CommentsResult.Success(
            comments = listOf(comment("top-1")),
            sortTokens = mapOf(CommentSort.TOP to "tok-top", CommentSort.NEWEST to "tok-newest"),
        ),
        pages = mutableMapOf("tok-newest" to CommentsResult.Success(listOf(comment("new-1")))),
    )

    @Test
    fun `the answer for the video before is given up and never shows on the next one`() = runTest(dispatcher) {
        val answers = FakeYouTubeComments(
            resultsByVideo = mutableMapOf(
                "vid-slow" to CommentsResult.Success(listOf(comment("slow-1"))),
                "vid-next" to CommentsResult.Success(listOf(comment("next-1"))),
            ),
        )
        val source = SlowComments(answers)
        val slow = source.hold("vid-slow")
        val (vm, work) = viewModel(source)

        vm.bind("vid-slow")
        advanceUntilIdle()
        vm.bind("vid-next")
        advanceUntilIdle()
        slow.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("vid-slow"), source.givenUp)
        assertEquals(listOf("next-1"), (vm.comments.value as CommentsState.Loaded).comments.map { it.id })
        work.cancel()
    }

    @Test
    fun `going back to Top gives up a slow Newest, and a second tap on Newest asks once`() = runTest(dispatcher) {
        val answers = bothSorts()
        val source = SlowComments(answers)
        val slow = source.hold("tok-newest")
        val (vm, work) = viewModel(source)
        vm.bind("vid-1")
        advanceUntilIdle()

        vm.selectCommentSort(CommentSort.NEWEST)
        advanceUntilIdle()
        vm.selectCommentSort(CommentSort.NEWEST)
        advanceUntilIdle()
        assertEquals(listOf("tok-newest"), answers.pageRequests)

        vm.selectCommentSort(CommentSort.TOP)
        slow.complete(Unit)
        advanceUntilIdle()

        val shown = vm.comments.value as CommentsState.Loaded
        assertEquals(CommentSort.TOP, shown.sort)
        assertFalse(shown.switchingSort)
        assertEquals(listOf("top-1"), shown.comments.map { it.id })
        assertEquals(listOf("tok-newest"), source.givenUp)
        work.cancel()
    }

    @Test
    fun `leaving a video whose Newest failed brings its Top comments back without asking`() = runTest(dispatcher) {
        val source = bothSorts().apply { pages["tok-newest"] = CommentsResult.Failure("503") }
        val (vm, work) = viewModel(source)
        vm.bind("vid-1")
        advanceUntilIdle()
        vm.selectCommentSort(CommentSort.NEWEST)
        advanceUntilIdle()

        vm.bind("vid-2")
        advanceUntilIdle()
        vm.bind("vid-1")
        advanceUntilIdle()

        val shown = vm.comments.value as CommentsState.Loaded
        assertEquals(CommentSort.TOP, shown.sort)
        assertEquals(listOf("top-1"), shown.comments.map { it.id })
        assertEquals(listOf("vid-1", "vid-2"), source.videoRequests)
        work.cancel()
    }

    @Test
    fun `a thread closed while it loads stays closed, and opening it again asks once`() = runTest(dispatcher) {
        val parent = comment("c1", replyCount = 2, replyToken = "rep-1")
        val answers = FakeYouTubeComments(
            result = CommentsResult.Success(listOf(parent)),
            repliesByToken = mutableMapOf(
                "rep-1" to RepliesResult.Success(listOf(comment("r1")), "rep-2"),
                "rep-2" to RepliesResult.Success(listOf(comment("r2")), null),
            ),
        )
        val source = SlowComments(answers)
        val first = source.hold("rep-1")
        val second = source.hold("rep-2")
        val (vm, work) = viewModel(source)
        vm.bind("vid-1")
        advanceUntilIdle()

        vm.toggleReplies(parent)
        advanceUntilIdle()
        vm.toggleReplies(parent)
        vm.toggleReplies(parent)
        advanceUntilIdle()
        assertEquals(RepliesState.Loading, vm.replies.value["c1"])
        vm.toggleReplies(parent)
        first.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.replies.value.isEmpty())

        vm.toggleReplies(parent)
        vm.loadMoreReplies("c1")
        advanceUntilIdle()
        vm.toggleReplies(parent)
        vm.toggleReplies(parent)
        assertTrue((vm.replies.value["c1"] as RepliesState.Loaded).loadingMore)
        second.complete(Unit)
        advanceUntilIdle()

        val shown = vm.replies.value["c1"] as RepliesState.Loaded
        assertEquals(listOf("r1", "r2"), shown.replies.map { it.id })
        assertFalse(shown.loadingMore)
        assertEquals(listOf("rep-1", "rep-2"), answers.replyRequests)
        work.cancel()
    }

    @Test
    fun `comments memory evicts the least recently used video past capacity`() {
        val memory = CommentsMemory(maxEntries = 2)
        memory.put("v1", VideoCommentsEntry(totalCountText = "1"))
        memory.put("v2", VideoCommentsEntry(totalCountText = "2"))
        assertEquals("1", memory.get("v1")?.totalCountText)
        memory.put("v3", VideoCommentsEntry(totalCountText = "3"))

        assertEquals("1", memory.get("v1")?.totalCountText)
        assertNull(memory.get("v2"))
        assertEquals("3", memory.get("v3")?.totalCountText)
    }

    @Test
    fun `comment timestamps reuse linkSpans and seekAskLine formats comment time links`() {
        val spans = linkSpans("Great moment at 1:23 and finale 1:02:03 plus https://example.test/notes")
        val seeks = spans.filterIsInstance<LinkSpan.Seek>()
        val webs = spans.filterIsInstance<LinkSpan.Web>()

        assertEquals(listOf(83_000L, 3_723_000L), seeks.map { it.positionMs })
        assertEquals(listOf("https://example.test/notes"), webs.map { it.url })
        assertTrue(
            seekAskLine(SeekAsk(SeekSource.COMMENT_TIME_LINK, 83_000L, "a time in a comment tapped"), 5_000L)
                .startsWith("dewidebug a time link in a comment asked for a seek from 5000ms to 83000ms"),
        )
    }
}
