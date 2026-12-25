package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.notifications.RunningDownload
import com.dewijones92.totum.notifications.RunningDownloadNotifications
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.library.ActiveDownload
import com.dewijones92.totum.ui.library.GroupContext
import com.dewijones92.totum.ui.library.LibraryViewModel
import com.dewijones92.totum.ui.library.foldActive
import com.dewijones92.totum.ui.library.runningSection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ADownloadSavedAsYouPlayItSaysSoTest {

    @get:Rule
    val compose = createComposeRule()

    private val state = DownloadState.Downloading(43, 100, DownloadPhase.BehindThePlayer)

    private val item = MediaItem(
        id = MediaItemId("a"),
        sourceId = SourceId("s"),
        title = "A long talk",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://example.test/a.mp3"),
    )

    private fun shownWithLettersTwiceAsLarge(content: @Composable () -> Unit) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, TWICE_AS_LARGE)) {
            TotumTheme(darkTheme = false) { Surface { content() } }
        }
    }

    @Test
    fun aRowOfEitherPillarSaysSoWithTheSameWords() {
        shownWithLettersTwiceAsLarge {
            Column {
                MediaKind.entries.forEach { pillar ->
                    MediaItemRow(
                        item = item.copy(id = MediaItemId(pillar.name)),
                        subtitleLines = emptyList(),
                        pillar = pillar,
                        onPlay = {},
                        downloadState = state,
                    )
                }
            }
        }

        assertEquals(MediaKind.entries.size, compose.assertWordsShowWhole("a row", hasText(WORDS)))
        TestShots.take("saved-as-you-play-it-rows-largest-letters")
    }

    @Test
    fun theDownloadsPageSaysSoWithTheSameWords() {
        shownWithLettersTwiceAsLarge {
            LazyColumn {
                runningSection(
                    foldActive(listOf(ActiveDownload.OnPhone(LibraryViewModel.InProgress(item, state)))),
                    GroupContext(),
                    onCancel = {},
                    onCancelMany = {},
                    onCancelAll = {},
                )
            }
        }

        assertEquals(1, compose.assertWordsShowWhole("the card", hasText(WORDS)))
        TestShots.take("saved-as-you-play-it-downloads-largest-letters")
    }

    @Test
    fun theNotificationSaysSoWithTheSameWords() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notifications = RunningDownloadNotifications(context, NotificationManagerCompat.from(context), { false }) {
            NotificationCompat.Builder(context, "unused")
        }

        val said = notifications.percentText(RunningDownload(item, 43, 100, DownloadPhase.BehindThePlayer))

        assertEquals(WORDS, said)
    }

    private companion object {
        const val TWICE_AS_LARGE = 2f
        const val WORDS = "⬇️ Web → 📱 Phone · 43% · 🎧 saved as you play it"
    }
}
