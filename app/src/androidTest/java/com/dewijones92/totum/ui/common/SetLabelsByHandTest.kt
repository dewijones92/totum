package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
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
import com.dewijones92.totum.data.labels.voices.VoicesNote
import com.dewijones92.totum.data.labels.voices.VoicesNotebook
import com.dewijones92.totum.data.labels.voices.VoicesOutcome
import com.dewijones92.totum.data.labels.voices.VoicesQuestion
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.assertWordsShowWhole
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.ui.player.ItemFactsCard
import com.dewijones92.totum.ui.player.LocalPlayingItem
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
        SourceId("https://lamps.example.com/feed.xml"),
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

        tap(words(R.string.label_always_on, "Lamp Room", words(R.string.label_several)))
        rowsSaying(conversation, 1)
    }

    private fun showOnASmallScreen(content: @Composable () -> Unit) = compose.setContent {
        val known = book.known.collectAsState()
        val pxPerDp = LocalWindowInfo.current.containerSize.width / WIDTH_DP
        CompositionLocalProvider(
            LocalItemLabels provides known,
            LocalLabelBook provides book,
            LocalDensity provides Density(pxPerDp, LARGEST_LETTERS),
        ) {
            TotumTheme(darkTheme = false) {
                Surface(Modifier.size(WIDTH_DP.dp, HEIGHT_DP.dp).testTag(SCREEN)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { content() }
                }
            }
        }
    }

    /** All of it is there: nothing is cut off, and nothing runs off the side. */
    private fun assertReadsInFull(text: String, times: Int = 1) = repeat(times) { which ->
        val all = compose.onAllNodesWithText(text, useUnmergedTree = true).assertCountEquals(times)
        val node = all[which].performScrollTo().fetchSemanticsNode()
        compose.assertWordsShowWhole(text, hasText(text))
        val screen = compose.onNodeWithTag(SCREEN).fetchSemanticsNode().boundsInRoot
        val right = node.positionInRoot.x + node.size.width
        assertTrue("$text ends at $right of ${screen.right}", right <= screen.right)
    }

    @Test
    fun onASmallScreenWithTheLargestLettersTheRowAndEveryChoiceReadInFull() {
        val maker = "The Lamp Room and Tide Tables Hour"
        val one = item("one", maker)
        showOnASmallScreen {
            MediaItemRow(one, rowFacts(one, MediaKind.PODCAST), MediaKind.PODCAST, onPlay = {})
            SetLabelsSection(one)
        }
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
        ).forEach { assertReadsInFull(it) }
        assertReadsInFull(words(R.string.label_let_totum), times = 2)
        TestShots.take("labels-set-largest-letters")

        tap(words(R.string.label_always, maker))
        val on = words(R.string.label_always_on, maker, "${words(R.string.label_several)} · $clip")
        rowsSaying(on, 1)
        assertReadsInFull(on)
        TestShots.take("labels-always-on-largest-letters")
    }

    private fun playing(item: MediaItem) = PlaybackState(
        itemId = item.id,
        title = item.title,
        artist = item.author,
        artworkUrl = null,
        isPlaying = false,
        positionMs = 0,
        durationMs = 60_000,
        speed = 1f,
        chapters = emptyList(),
    )

    @Test
    fun theFiltersKeepOnlyTheKnownConversationAndTheItemPageSaysWhatNobodyCanTell() {
        val talk = item("talk")
        val list = listOf(talk, item("unknown"))
        book.setByHand(talk) { it.copy(voices = Voices.SEVERAL) }
        showOnASmallScreen {
            var filters by remember { mutableStateOf(ItemFilters()) }
            FilterSections(filters) { filters = it }
            list.filteredByItems(filters) { it }.forEach { Text(it.title) }
            // The page has places of its own to read from; the labels and the letters stay those of this test.
            val labels = LocalItemLabels.current
            val density = LocalDensity.current
            ProvidePlayStates(remember { FakeAppContainer() }, onOpenSource = {}) {
                CompositionLocalProvider(
                    LocalItemLabels provides labels,
                    LocalDensity provides density,
                    LocalPlayingItem provides talk,
                ) { ItemFactsCard(playing(talk)) }
            }
        }
        rowsSaying("Tide tables unknown", 1)

        tap(words(R.string.filter_conversations))
        rowsSaying("Tide tables unknown", 0)
        rowsSaying("Tide tables talk", 1)

        listOf(
            R.string.filter_voices,
            R.string.filter_conversations,
            R.string.filter_one_person,
            R.string.filter_clips,
            R.string.filter_hide_clips,
        ).forEach { assertReadsInFull(words(it)) }
        TestShots.take("labels-filters-largest-letters")

        val several = words(R.string.label_several) + "\n" + words(R.string.label_by_you)
        listOf(
            words(R.string.item_fact_who_talks),
            several,
            words(R.string.item_fact_clip),
            words(R.string.label_cannot_tell),
        ).forEach { assertReadsInFull(it) }
        TestShots.take("labels-on-the-item-page-largest-letters")
    }

    @Test
    fun theItemPageSaysThatTheAiAtHomeSaidItOrWhyItCouldNot() {
        val talk = item("talk")
        val silent = item("silent")
        val container = FakeAppContainer()
        runBlocking {
            book.saidByTheAi(talk.id, Voices.SEVERAL)
            container.voicesNotes.note(silent.id, VoicesOutcome.NO_TRANSCRIPT, VoicesQuestion.VERSION)
        }
        showOnASmallScreen {
            val labels = LocalItemLabels.current
            val density = LocalDensity.current
            ProvidePlayStates(container, onOpenSource = {}) {
                CompositionLocalProvider(LocalItemLabels provides labels, LocalDensity provides density) {
                    listOf(talk, silent).forEach {
                        CompositionLocalProvider(LocalPlayingItem provides it) { ItemFactsCard(playing(it)) }
                    }
                }
            }
        }
        val byTheAi = words(R.string.label_several) + "\n" + words(R.string.label_by_ai)
        rowsSaying(byTheAi, 1)
        assertReadsInFull(byTheAi)
        TestShots.take("labels-from-the-ai-at-home-largest-letters")
        assertReadsInFull(words(R.string.label_cannot_tell) + "\n" + words(R.string.label_why_no_transcript))
        TestShots.take("labels-why-the-ai-could-not-tell-largest-letters")
    }

    @Test
    fun rowsShowConversationOnePersonWaitingAndCannotTellClearly() {
        val conversation = item("talk").copy(title = "Tide tables conversation")
        val onePerson = item("solo").copy(title = "Lighthouse solo log")
        val waiting = item("waiting").copy(title = "Harbour forecast")
        val unclear = item("unclear").copy(title = "Old radio signal")
        val song = item("song").copy(title = "Harbour ballad", contentKind = MediaContentKind.MUSIC)
        runBlocking {
            book.saidByTheAi(conversation.id, Voices.SEVERAL)
            book.saidByTheAi(onePerson.id, Voices.ONE)
        }
        val notebook = mutableStateOf(
            VoicesNotebook(
                notes = mapOf(unclear.id.value to VoicesNote(VoicesOutcome.NO_TRANSCRIPT, VoicesQuestion.VERSION, 1L)),
            ),
        )
        val askEnabled = mutableStateOf(true)
        compose.setContent {
            val known = book.known.collectAsState()
            CompositionLocalProvider(
                LocalItemLabels provides known,
                LocalLabelBook provides book,
                LocalVoicesNotebook provides notebook,
                LocalAskWhoTalks provides askEnabled,
            ) {
                TotumTheme(darkTheme = false) {
                    Surface(Modifier.fillMaxSize().safeDrawingPadding().testTag(SCREEN)) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            listOf(conversation, onePerson, waiting, unclear, song).forEach { row ->
                                MediaItemRow(row, rowFacts(row, MediaKind.PODCAST), MediaKind.PODCAST, onPlay = {})
                            }
                        }
                    }
                }
            }
        }
        listOf(
            R.string.label_conversation,
            R.string.label_one,
            R.string.label_waiting,
            R.string.label_cannot_tell,
        ).forEach { id ->
            val text = words(id)
            compose.waitUntil(TIMEOUT_MS) {
                compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size == 1
            }
        }
        TestShots.take("conversation-labels", withoutToasts = true)

        listOf(
            R.string.label_conversation,
            R.string.label_one,
            R.string.label_waiting,
            R.string.label_cannot_tell,
        ).forEach { assertReadsInFull(words(it)) }
    }

    private companion object {
        const val SCREEN = "small-screen"
        const val WIDTH_DP = 360f
        const val HEIGHT_DP = 640f
        const val LARGEST_LETTERS = 2f
        const val TIMEOUT_MS = 10_000L
    }
}
