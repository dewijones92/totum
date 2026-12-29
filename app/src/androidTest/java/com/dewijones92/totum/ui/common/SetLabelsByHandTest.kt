package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.dewijones92.totum.ui.mainThreadScope
import kotlinx.coroutines.cancel
import org.junit.After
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

    private fun item(id: String) = MediaItem(
        MediaItemId(id),
        SourceId("show"),
        "Tide tables $id",
        publishedAt = null,
        duration = null,
        author = "Lamp Room",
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

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
