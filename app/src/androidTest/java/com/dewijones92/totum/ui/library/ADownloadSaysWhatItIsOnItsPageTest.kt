package com.dewijones92.totum.ui.library

import android.content.ClipboardManager
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadPace
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.NOT_FETCHED_BY_ITSELF
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.TriesSoFar
import com.dewijones92.totum.domain.WhatCame
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.notifications.RunningDownload
import com.dewijones92.totum.notifications.RunningDownloadNotifications
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.assertWordsShowWhole
import com.dewijones92.totum.ui.common.DOWNLOAD_DETAILS_TAG
import com.dewijones92.totum.ui.common.DOWNLOAD_FACTS_TAG
import com.dewijones92.totum.ui.common.DOWNLOAD_SHEET_TAG
import com.dewijones92.totum.ui.common.DownloadRoom
import com.dewijones92.totum.ui.common.DownloadSheetContent
import com.dewijones92.totum.ui.common.LocalDownloadFacts
import com.dewijones92.totum.ui.common.LocalDownloadRoom
import com.dewijones92.totum.ui.common.LocalHomeJobs
import com.dewijones92.totum.ui.common.Recompositions
import com.dewijones92.totum.ui.common.told
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class ADownloadSaysWhatItIsOnItsPageTest {

    @get:Rule
    val compose = createComposeRule()

    private fun talk(id: String, title: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("yt"),
        title = title,
        publishedAt = null,
        duration = null,
        author = "Made-up Lectures",
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private val running = talk("running", "How a made-up lighthouse works")
    private val waiting = talk("waiting", "A walk along a made-up canal")
    private val failed = talk("failed", "The long history of a made-up bridge")

    private val soundFacts = DownloadFacts(
        AskedBy.THE_APP,
        beganAtMs = System.currentTimeMillis() - 9_000,
        soundOnly = true,
        came = WhatCame(
            DownloadRoute.SIGNED_IN,
            FetchedFormat(Carries.SOUND, "251", "webm", "opus", kbps = 128, language = "en", sizeBytes = 41_000_000),
            OfferedFormats(sounds = 0, films = 3, pictures = 0),
            listOf("🎧 yt-dlp says there is no sound by itself"),
        ),
        pace = DownloadPace(2_100_000, 11),
        tries = TriesSoFar(2, 5, "the connection broke"),
        wifiOnly = true,
    )

    private val facts = mutableStateOf(
        mapOf(
            running.id to soundFacts,
            waiting.id to DownloadFacts(AskedBy.A_PERSON, soundOnly = false, wifiOnly = false, mostHeight = 1080),
            failed.id to DownloadFacts(AskedBy.THE_APP, 1, 2, soundOnly = true),
        ),
    )
    private val onlyAFilm = "🎬 There was only the whole film, ${formatBytes(1_050_000_000)}. Only its sound " +
        "was wanted (at most ${formatBytes(123_000_000)}), $NOT_FETCHED_BY_ITSELF"
    private val retried = mutableListOf<MediaItemId>()
    private val behindTwo = DownloadState.Downloading(0, null, DownloadPhase.WaitingForSlot(2, 0))
    private val waitingState = mutableStateOf<DownloadState.Downloading?>(behindTwo)
    private val room = AtomicLong(12_000_000_000)
    private val atHome = mutableStateOf(emptyMap<MediaItemId, HomeJob>())

    private fun show(section: DownloadsSection, letters: Float = 1f) = shown(letters) { Page(section) }

    private fun shown(letters: Float, content: @Composable () -> Unit) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, letters),
            LocalDownloadFacts provides facts,
            LocalDownloadRoom provides DownloadRoom(room::get),
            LocalHomeJobs provides atHome,
        ) {
            TotumTheme { Surface(content = content) }
        }
    }

    @Composable
    private fun Page(section: DownloadsSection) = DownloadsContent(
        downloaded = emptyList(),
        inProgress = listOfNotNull(
            LibraryViewModel.InProgress(running, DownloadState.Downloading(18_000_000, 41_000_000)),
            waitingState.value?.let { LibraryViewModel.InProgress(waiting, it) },
        ),
        failed = listOf(
            LibraryViewModel.Failed(failed, onlyAFilm, cause = DownloadFailureCause.TOO_BIG_FOR_SOUND),
        ),
        storage = StorageUsage(itemCount = 0, usedBytes = 0, freeBytes = 12_000_000_000),
        sort = DownloadSort.DEFAULT,
        onBack = {},
        onPlay = {},
        onDelete = {},
        onCancel = {},
        onCancelAll = {},
        onRetry = { retried += it },
        onDismiss = {},
        onAddToPlaylist = {},
        onSetSort = {},
        sections = Sections(current = section),
        mobileBytesToday = 64_000_000,
    )

    /** The list draws only what fits, and CI's screen is small. */
    private fun onThePage(what: SemanticsMatcher): SemanticsNodeInteraction {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(what)
        return compose.onNode(what).assertExists()
    }

    private fun details(item: MediaItem) = "$DOWNLOAD_DETAILS_TAG-${item.id.value}"

    @Test
    fun theMainFactsAreOnTheRowAndTheSumIsOnTop() {
        show(DownloadsSection.IN_PROGRESS)

        val sum = onThePage(hasTestTag(DOWNLOADS_SUM_TAG))
        listOf(
            "⬇️ 1 running",
            "⏳ 1 waiting",
            "❌ 1 failed",
            "📦 At least ${formatBytes(23_000_000)} still to come (1 size not known yet)",
            "💾 $ROOM free on the phone",
            "📶 ${formatBytes(64_000_000)} of mobile data used today",
        ).forEach { sum.assert(hasText(it)) }
        TestShots.take("download-facts-sum-and-running")
        onThePage(hasText(MAIN))
        onThePage(hasText("⏳ Waiting for a slot (2 ahead)", substring = true))
        onThePage(hasTestTag(details(waiting)))
        onThePage(hasText("🎬 The film was asked for · at most 1080p"))
        TestShots.take("download-facts-waiting")
    }

    @Test
    fun theRestIsOneTapAway() {
        show(DownloadsSection.IN_PROGRESS)
        onThePage(hasTestTag(details(running))).performClick()

        compose.onNodeWithTag(DOWNLOAD_SHEET_TAG).assertIsDisplayed()
        listOf(
            "🎛️ Opus, 128 kbit/s, webm, format 251",
            "🗣️ English",
            "🛣️ Came by the app's own signed-in route",
            "↪️ Tried before that: 🎧 yt-dlp says there is no sound by itself",
            "📋 To choose from: no sound by itself, 3 films with sound",
            "🤖 Started by the app",
            "🔁 Retry 2 of 5, last time: the connection broke",
            "📶 May use Wi-Fi only",
            "📁 Kept on: 📱 Phone · $ROOM free",
            "📋 Copy",
        ).forEach { compose.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        TestShots.take("download-facts-sheet", withoutToasts = true)
    }

    @Test
    fun theDetailsStayOpenWhenTheDownloadGoesToAnotherSectionAndCloseWhenItIsGone() {
        show(DownloadsSection.IN_PROGRESS)
        onThePage(hasTestTag(details(waiting))).performClick()
        compose.onNodeWithTag(DOWNLOAD_SHEET_TAG).assertIsDisplayed()

        compose.runOnIdle { waitingState.value = DownloadState.Downloading(5_000_000, 90_000_000) }
        compose.mainClock.advanceTimeBy(LONGER_THAN_A_SECOND_MS)
        compose.waitForIdle()

        compose.onNodeWithTag(DOWNLOAD_SHEET_TAG).assertExists()
        compose.onNode(hasText("${formatBytes(5_000_000)} of", substring = true) and inTheSheet).assertExists()

        compose.runOnIdle { waitingState.value = null }
        compose.mainClock.advanceTimeBy(LONGER_THAN_A_SECOND_MS)
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(DOWNLOAD_SHEET_TAG).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun theFreeSpaceGoesDownWhileADownloadFillsItAndOnlyItsLineIsDrawn() {
        show(DownloadsSection.IN_PROGRESS)
        onThePage(hasTestTag(DOWNLOADS_SUM_TAG)).assert(hasText("💾 $ROOM free on the phone"))

        compose.waitForIdle()
        val before = Recompositions.of(DOWNLOADS_PAGE)
        room.set(7_000_000_000)

        val less = hasText("💾 ${formatBytes(7_000_000_000)} free on the phone")
        compose.waitUntil(WAIT_MS) {
            compose.mainClock.advanceTimeBy(READ_THE_SPACE_EVERY_MS)
            compose.onAllNodes(hasTestTag(DOWNLOADS_SUM_TAG) and less).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("the page around the sum is not drawn", before, Recompositions.of(DOWNLOADS_PAGE))
    }

    @Test
    fun oneThatWaitsToBeCopiedFromThePiSaysSo() {
        val copy = HomeJob("waiting", PlayableItem(waiting, PlayHandle.Podcast()).toBackup(), HomeJobState.DONE, true)
        atHome.value = mapOf(waiting.id to copy)
        show(DownloadsSection.IN_PROGRESS)

        onThePage(hasText("🏠 Pi → 📱 Phone · ⏳ Waiting for a slot (2 ahead)", substring = true))
    }

    @Test
    fun aFilmSaysItsHeightAndItsCodec() {
        val film = FetchedFormat(Carries.FILM, "137", "mp4", "mp4a.40.2", "avc1.640028", height = 1080)
        facts.value += running.id to DownloadFacts(soundOnly = false, came = WhatCame(DownloadRoute.YT_DLP, film))
        show(DownloadsSection.IN_PROGRESS)

        onThePage(hasText("🎬 Film · 1080p · H.264\n", substring = true))
        TestShots.take("download-facts-film")
    }

    @Test
    fun allOfItCanBeCopied() {
        val told = DownloadState.Downloading(18_000_000, 41_000_000).told(MediaKind.VIDEO, soundFacts)!!
        shown(letters = 1f) { DownloadSheetContent(running, told, onFetchAnyway = null) }

        compose.onNodeWithText("📋 Copy").performScrollTo().performClick()

        val clipboard = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(ClipboardManager::class.java)
        val copied = compose.runOnIdle { clipboard.primaryClip?.getItemAt(0)?.text?.lines().orEmpty() }
        assertEquals(running.title, copied.first())
        assertEquals("🛣️ Came by the app's own signed-in route", copied.single { it.startsWith("🛣️") })
    }

    @Test
    fun aFailedOneOffersTheFilmInItsDetailsToo() {
        show(DownloadsSection.FAILED)
        val button = onThePage(hasTestTag(details(failed)))
        TestShots.take("download-facts-failed")
        button.performClick()

        compose.onNode(hasText(onlyAFilm) and inTheSheet).assertExists()
        compose.onNode(hasText("🎬 Fetch it anyway") and inTheSheet).performScrollTo().performClick()

        assertEquals(listOf(failed.id), retried)
    }

    private val inTheSheet = hasAnyAncestor(hasTestTag(DOWNLOAD_SHEET_TAG))

    @Test
    fun withLettersTwiceAsLargeNothingIsCutOff() {
        show(DownloadsSection.IN_PROGRESS, letters = 2f)

        onThePage(hasText(MAIN))
        assertEquals(1, compose.assertWordsShowWhole("the row", hasText(MAIN)))
        TestShots.take("download-facts-largest-letters")
    }

    /** The sheet is a window of its own, which takes its letters from the phone and not from the page. */
    @Test
    fun withLettersTwiceAsLargeTheDetailsAreReadToTheEnd() {
        val told = DownloadState.Downloading(18_000_000, 41_000_000).told(MediaKind.VIDEO, soundFacts)!!
        shown(letters = 2f) { DownloadSheetContent(running, told, onFetchAnyway = {}) }

        TestShots.take("download-facts-sheet-largest-letters")
        compose.assertWordsShowWhole("the sheet", hasAnyAncestor(hasTestTag(DOWNLOAD_SHEET_TAG)))
        compose.onNodeWithText("📁 Kept on: 📱 Phone · $ROOM free").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("🎬 Fetch it anyway").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun newsOfOneDownloadDrawsOnlyItsOwnLineAndAScreenReaderIsNotToldTheSeconds() {
        show(DownloadsSection.IN_PROGRESS)
        onThePage(hasText(MAIN))
        compose.waitForIdle()
        val spoken = compose.onNodeWithTag("$DOWNLOAD_FACTS_TAG-running", useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        val before = Recompositions.of(DOWNLOAD_FACTS_TAG)
        val pageBefore = Recompositions.of(DOWNLOADS_PAGE)

        repeat(TICKS) { tick ->
            val next = soundFacts.copy(pace = DownloadPace(2_100_000, 10L - tick))
            compose.runOnIdle { facts.value += running.id to next }
            compose.waitForIdle()
        }

        val drawn = Recompositions.of(DOWNLOAD_FACTS_TAG) - before
        assertEquals("only the line of the one that moved", TICKS.toLong(), drawn)
        assertEquals("not the page", pageBefore, Recompositions.of(DOWNLOADS_PAGE))
        compose.onNodeWithContentDescription(spoken.single(), useUnmergedTree = true).assertExists()
        assertEquals("no seconds in it", false, "left" in spoken.single())
    }

    @Test
    fun theNotificationSaysTheSameWords() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notifications = RunningDownloadNotifications(
            context,
            NotificationManagerCompat.from(context),
            { false },
            { facts.value[it] },
        ) { NotificationCompat.Builder(context, "unused") }

        val said = notifications.percentText(RunningDownload(running, 18_000_000, 41_000_000))

        assertEquals("⬇️ Web → 📱 Phone · 43% · ${MAIN.replace("\n", " · ")}", said)
    }

    private companion object {
        const val TICKS = 5
        const val LONGER_THAN_A_SECOND_MS = 1_500L
        const val WAIT_MS = 10_000L
        val ROOM = formatBytes(12_000_000_000)
        val MAIN = "🎧 Sound only · Opus 128 kbit/s\n${formatBytes(18_000_000)} of ${formatBytes(41_000_000)} · " +
            "${formatBytes(2_100_000)}/s · about 11 s left"
    }
}
