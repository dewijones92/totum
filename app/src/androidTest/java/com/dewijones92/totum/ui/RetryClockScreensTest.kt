package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.RetryPlan
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeRetry
import com.dewijones92.totum.data.phone.google.PickerState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Operation
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Retrying
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.OperationsStrip
import com.dewijones92.totum.ui.common.homeStateText
import com.dewijones92.totum.ui.library.GroupContext
import com.dewijones92.totum.ui.library.LibraryViewModel
import com.dewijones92.totum.ui.library.PickCard
import com.dewijones92.totum.ui.library.retryRows
import com.dewijones92.totum.ui.library.retryingSection
import org.junit.Rule
import org.junit.Test
import java.text.DateFormat
import java.util.Date

class RetryClockScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val atMs = System.currentTimeMillis() + 4 * 60_000L
    private val clock = DateFormat.getTimeInstance(DateFormat.SHORT, resources.configuration.locales[0])
        .format(Date(atMs))

    private val media = MediaItem(
        id = MediaItemId("retry000001"),
        sourceId = SourceId("s"),
        title = "Tennis rally",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=retry000001"),
    )

    @Test
    fun everySurfaceThatSaysARetryNamesTheSameClockTime() {
        val failed = LibraryViewModel.Failed(media, "the connection dropped", RetryPlan(2, 5, atMs))
        val job = HomeJob(
            id = "j1",
            item = PlayableItem(media, PlayHandle.Video(media.mediaUrl!!)).toBackup(),
            state = HomeJobState.WAITING,
            audioOnly = false,
            error = "the connection dropped",
            retry = HomeRetry(2, 5, atMs),
        )
        val operation = Operation(
            id = 1,
            key = "k",
            kind = OperationKind.HOME_DOWNLOAD,
            subject = "Tennis rally",
            retry = Retrying(2, 5, atMs, "the connection dropped"),
        )

        compose.setContent {
            TotumTheme {
                Column {
                    OperationsStrip(listOf(operation), padStatusBar = false, onCancel = {})
                    LazyColumn {
                        retryingSection(
                            retryRows(listOf(failed), emptyList()),
                            GroupContext(),
                            onRetryNow = {},
                            onCancel = {},
                            onCancelMany = {},
                        )
                    }
                    Text(homeStateText(job))
                }
            }
        }

        compose.onNodeWithText("Retrying 2 of 5 at $clock: the connection dropped", substring = true).assertExists()
        compose.onNodeWithText("Retry 2 of 5 at $clock — the connection dropped", substring = true).assertExists()
        compose.onNodeWithText("retrying 2 of 5 at $clock: the connection dropped", substring = true).assertExists()
        TestShots.take("retry-clock-surfaces")
    }

    @Test
    fun aGooglePhotosFailureShowsOneEmojiNotTwo() {
        compose.setContent {
            TotumTheme {
                Column {
                    PickCard(
                        PickerState.Failed("🚫 Google sign-in came back with the wrong state; try again"),
                        {},
                        {},
                        {},
                        {},
                    )
                    PickCard(PickerState.Failed("Sign-in didn't finish; tap to try again"), {}, {}, {}, {})
                }
            }
        }

        compose.onNodeWithText("🚫 Google sign-in came back with the wrong state; try again").assertExists()
        compose.onNodeWithText("❌ Sign-in didn't finish; tap to try again").assertExists()
        TestShots.take("google-failure-one-emoji")
    }
}
