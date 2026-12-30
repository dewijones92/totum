package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.player.COMMENT_BODY_TAG
import com.dewijones92.totum.ui.player.COMMENT_CREATOR_TAG
import com.dewijones92.totum.ui.player.COMMENT_EDITED_TAG
import com.dewijones92.totum.ui.player.COMMENT_EXPAND_TAG
import com.dewijones92.totum.ui.player.COMMENT_HEARTED_TAG
import com.dewijones92.totum.ui.player.COMMENT_LOAD_MORE_TAG
import com.dewijones92.totum.ui.player.COMMENT_PINNED_TAG
import com.dewijones92.totum.ui.player.COMMENT_REPLIES_MORE_TAG
import com.dewijones92.totum.ui.player.COMMENT_REPLIES_TOGGLE_TAG
import com.dewijones92.totum.ui.player.COMMENT_RETRY_TAG
import com.dewijones92.totum.ui.player.COMMENT_SORT_NEWEST_TAG
import com.dewijones92.totum.ui.player.COMMENT_SORT_TOP_TAG
import com.dewijones92.totum.ui.player.CommentReplies
import com.dewijones92.totum.ui.player.CommentsSection
import com.dewijones92.totum.ui.player.SeekAsk
import com.dewijones92.totum.ui.player.SeekSource
import com.dewijones92.totum.ui.player.WatchActions
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.RepliesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerCommentsUpgradeTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val longEssay = List(8) { index ->
        "Workshop paragraph ${index + 1}: Rowan Vale explains how the cedar joinery settles after winter rain."
    }.joinToString(" ")

    private val topComments = listOf(
        Comment(
            id = "pinned-1",
            author = "Rowan Vale",
            authorAvatarUrl = null,
            text = "Jump to 1:23 for the bench jig and 1:02:03 for the finish coat.",
            publishedTime = "2 days ago",
            likeCount = "1.4K",
            replyCount = 12,
            isCreator = true,
            isVerified = true,
            replyToken = "rep-pinned",
            isPinned = true,
            replyCountText = "12",
        ),
        Comment(
            id = "hearted-2",
            author = "Bramwell Oaks",
            authorAvatarUrl = null,
            text = longEssay,
            publishedTime = "5 hours ago",
            likeCount = "89",
            replyCount = 0,
            isCreator = false,
            isVerified = false,
            isHearted = true,
            isEdited = true,
        ),
    )

    private val newestComments = listOf(
        Comment(
            id = "new-1",
            author = "Maren Finch",
            authorAvatarUrl = null,
            text = "Fresh off the lathe, thanks for sharing the measurements!",
            publishedTime = "12 minutes ago",
            likeCount = "3",
            replyCount = 0,
            isCreator = false,
            isVerified = false,
        ),
    )

    private val pinnedReplies = listOf(
        Comment(
            id = "rep-1",
            author = "Toby Alder",
            authorAvatarUrl = null,
            text = "Tried the 1:23 jig last weekend and it held dead square.",
            publishedTime = "1 day ago",
            likeCount = "19",
            replyCount = 0,
            isCreator = false,
            isVerified = false,
            isHearted = true,
        ),
    )

    private fun renderComments(
        initialState: CommentsState,
        initialReplies: Map<String, RepliesState> = emptyMap(),
        fontScale: Float = 1f,
        onSeekTo: (SeekAsk) -> Unit = {},
        onRetry: () -> Unit = {},
        onSelectSort: (CommentSort) -> Unit = {},
        onLoadMoreComments: () -> Unit = {},
        onToggleReplies: (Comment) -> Unit = {},
        onLoadMoreReplies: (String) -> Unit = {},
    ) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                TotumTheme {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                        ) {
                            CommentsSection(
                                comments = initialState,
                                watchActions = WatchActions.ReadOnly,
                                replies = CommentReplies(
                                    threads = initialReplies,
                                    onToggle = onToggleReplies,
                                    onLoadMore = onLoadMoreReplies,
                                    onRetry = onRetry,
                                    onSelectSort = onSelectSort,
                                    onLoadMoreComments = onLoadMoreComments,
                                ),
                                onSeekTo = onSeekTo,
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun richCommentsShowBadgesLongTextExpandAndCaptureScreenshots() {
        val state = CommentsState.Loaded(
            comments = topComments,
            sort = CommentSort.TOP,
            availableSorts = setOf(CommentSort.TOP, CommentSort.NEWEST),
            totalCountText = "1,482",
            moreToken = "page-2",
        )
        renderComments(state)

        compose.onNodeWithText("Comments · 1,482").assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_SORT_TOP_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_SORT_NEWEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_PINNED_TAG + "pinned-1").assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_CREATOR_TAG + "pinned-1").assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_REPLIES_TOGGLE_TAG + "pinned-1").assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_HEARTED_TAG + "hearted-2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_EDITED_TAG + "hearted-2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_LOAD_MORE_TAG).performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag(COMMENT_PINNED_TAG + "pinned-1").performScrollTo()
        TestShots.take("comments-rich-list", withoutToasts = true)

        compose.onNodeWithTag(COMMENT_EXPAND_TAG + "hearted-2").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.show_less)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun richCommentsRemainReadableAtLargestFontSize() {
        val state = CommentsState.Loaded(
            comments = topComments,
            sort = CommentSort.TOP,
            availableSorts = setOf(CommentSort.TOP, CommentSort.NEWEST),
            totalCountText = "1,482",
            moreToken = "page-2",
        )
        renderComments(state, fontScale = 2f)

        compose.onNodeWithTag(COMMENT_SORT_TOP_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_SORT_NEWEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_PINNED_TAG + "pinned-1").assertIsDisplayed()
        TestShots.take("comments-rich-list-largest-letters", withoutToasts = true)
    }

    @Test
    fun expandingRepliesAndSwitchingSortOrderWorkCleanly() {
        var state by mutableStateOf<CommentsState>(
            CommentsState.Loaded(
                comments = topComments,
                sort = CommentSort.TOP,
                availableSorts = setOf(CommentSort.TOP, CommentSort.NEWEST),
                totalCountText = "1,482",
                moreToken = "page-2",
            ),
        )
        var threads by mutableStateOf<Map<String, RepliesState>>(emptyMap())
        val selectedSorts = mutableListOf<CommentSort>()

        compose.setContent {
            TotumTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        CommentsSection(
                            comments = state,
                            watchActions = WatchActions.ReadOnly,
                            replies = CommentReplies(
                                threads = threads,
                                onToggle = { parent ->
                                    threads = if (threads.containsKey(parent.id)) {
                                        threads - parent.id
                                    } else {
                                        threads + (parent.id to RepliesState.Loaded(pinnedReplies, "more-rep"))
                                    }
                                },
                                onLoadMore = {},
                                onSelectSort = { sort ->
                                    selectedSorts += sort
                                    state = (state as CommentsState.Loaded).copy(
                                        comments = if (sort == CommentSort.NEWEST) newestComments else topComments,
                                        sort = sort,
                                    )
                                },
                            ),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag(COMMENT_REPLIES_TOGGLE_TAG + "pinned-1").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Toby Alder").assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_REPLIES_MORE_TAG + "pinned-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_PINNED_TAG + "pinned-1").performScrollTo()
        TestShots.take("comments-replies-expanded", withoutToasts = true)

        compose.onNodeWithTag(COMMENT_SORT_NEWEST_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(CommentSort.NEWEST), selectedSorts)
        compose.onNodeWithText("Maren Finch").assertIsDisplayed()
    }

    @Test
    fun tappingATimestampInACommentSeeksPlayback() {
        val seeks = mutableListOf<SeekAsk>()
        val timestampOnly = Comment(
            id = "ts-1",
            author = "Sera Lind",
            authorAvatarUrl = null,
            text = "1:23",
            publishedTime = "1 hour ago",
            likeCount = "4",
            replyCount = 0,
            isCreator = false,
            isVerified = false,
        )
        renderComments(
            initialState = CommentsState.Loaded(comments = listOf(timestampOnly)),
            onSeekTo = { seeks += it },
        )

        compose.onNodeWithTag(COMMENT_BODY_TAG + "ts-1").performClick()
        compose.waitForIdle()

        assertEquals(1, seeks.size)
        assertEquals(SeekSource.COMMENT_TIME_LINK, seeks.single().source)
        assertEquals(83_000L, seeks.single().toMs)
    }

    @Test
    fun errorDisabledAndEmptyStatesAreDistinctAndRetryable() {
        var retried = 0
        var state by mutableStateOf<CommentsState>(CommentsState.Error)

        compose.setContent {
            TotumTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        CommentsSection(
                            comments = state,
                            watchActions = WatchActions.ReadOnly,
                            replies = CommentReplies.None.copy(onRetry = { retried++ }),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(compose.activity.getString(R.string.comments_error)).assertIsDisplayed()
        compose.onNodeWithTag(COMMENT_RETRY_TAG).performClick()
        assertEquals(1, retried)

        compose.runOnUiThread { state = CommentsState.Disabled }
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.comments_disabled)).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag(COMMENT_RETRY_TAG).fetchSemanticsNodes().isEmpty())

        compose.runOnUiThread { state = CommentsState.Loaded(emptyList()) }
        compose.waitForIdle()
        compose.onNodeWithText(compose.activity.getString(R.string.comments_empty)).assertIsDisplayed()
    }
}
