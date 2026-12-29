package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.assertWordsShowWhole
import com.dewijones92.totum.ui.mainThreadScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SetLabelsByHandTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()
    private val book = LabelBook(InMemoryItemLabelStore(), scope)

    @After
    fun stop() = scope.cancel()

    private fun item(id: String, author: String = "Lamp Room") = MediaItem(
        MediaItemId(id),
        SourceId("show"),
        "Tide tables $id",
        publishedAt = null,
        duration = null,
        author = author,
    )

    private fun words(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun rowsSaying(text: String, count: Int) = compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().size == count
    }

    @Test
    fun aLabelSetByHandIsOnTheRowAndAlwaysCoversTheWholeShow() {
        compose.setContent {
            val known = book.known.collectAsState()
            CompositionLocalProvider(LocalItemLabels provides known, LocalLabelBook provides book) {
                TotumTheme {
                    Surface {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            listOf(item("one"), item("two")).forEach { row ->
                                rowFacts(row, MediaKind.PODCAST).forEach { Text(it) }
                            }
                            SetLabelsSection(item("one"))
                        }
                    }
                }
            }
        }
        val conversation = words(R.string.label_conversation)
        rowsSaying(conversation, 0)

        compose.onNodeWithTag(SET_LABELS_TAG).performClick()
        compose.onNodeWithTag(SET_LABELS_LIST_TAG).assertIsDisplayed()
        tap(words(R.string.label_several))
        rowsSaying(conversation, 1)

        tap(words(R.string.label_always, "Lamp Room"))
        rowsSaying(conversation, 2)
        TestShots.take("labels-set-by-hand")

        tap(words(R.string.label_always_on, "Lamp Room"))
        rowsSaying(conversation, 1)
    }

    private fun showOnASmallScreen(item: MediaItem) = compose.setContent {
        val known = book.known.collectAsState()
        val pxPerDp = LocalWindowInfo.current.containerSize.width / WIDTH_DP
        CompositionLocalProvider(
            LocalItemLabels provides known,
            LocalLabelBook provides book,
            LocalDensity provides Density(pxPerDp, LARGEST_LETTERS),
        ) {
            TotumTheme(darkTheme = false) {
                Surface(Modifier.size(WIDTH_DP.dp, HEIGHT_DP.dp).testTag(SCREEN)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        MediaItemRow(item, rowFacts(item, MediaKind.PODCAST), MediaKind.PODCAST, onPlay = {})
                        SetLabelsSection(item)
                    }
                }
            }
        }
    }

    /** All of it is there: nothing is cut off, and nothing runs off the side. */
    private fun assertReadsInFull(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
        compose.assertWordsShowWhole(text, hasText(text))
        val screen = compose.onNodeWithTag(SCREEN).fetchSemanticsNode().boundsInRoot
        val right = node.positionInRoot.x + node.size.width
        assertTrue("$text ends at $right of ${screen.right}", right <= screen.right)
    }

    @Test
    fun onASmallScreenWithTheLargestLettersTheRowAndEveryChoiceReadInFull() {
        val maker = "The Lamp Room and Tide Tables Hour"
        showOnASmallScreen(item("one", maker))
        compose.onNodeWithTag(SET_LABELS_TAG).performScrollTo().performClick()
        val clip = words(R.string.label_clip)
        tap(words(R.string.label_several))
        tap(clip)
        val both = "${words(R.string.label_conversation)} · $clip"
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(both, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        assertReadsInFull(both)
        TestShots.take("labels-on-a-row-largest-letters")
        listOf(
            words(R.string.label_set),
            words(R.string.label_several),
            words(R.string.label_one),
            clip,
            words(R.string.label_whole),
            words(R.string.label_always, maker),
        ).forEach(::assertReadsInFull)
        TestShots.take("labels-set-largest-letters")
    }

    private companion object {
        const val SCREEN = "small-screen"
        const val WIDTH_DP = 360f
        const val HEIGHT_DP = 640f
        const val LARGEST_LETTERS = 2f
        const val TIMEOUT_MS = 10_000L
    }
}
