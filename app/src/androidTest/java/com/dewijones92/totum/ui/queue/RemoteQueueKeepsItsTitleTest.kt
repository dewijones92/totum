package com.dewijones92.totum.ui.queue

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.targets.ContextTargetWords
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.mainThreadScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RemoteQueueKeepsItsTitleTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()

    @After
    fun stop() = scope.cancel()

    private class Pi(var targets: List<TargetState>) : TargetsApi {
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(targets))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
    }

    private fun item(id: String) = BackupItem(
        id,
        "feed",
        "Episode $id",
        mediaUrl = "https://example.com/$id.mp3",
        contentKind = "STANDARD",
        playbackType = "AUDIO",
    )

    private fun show(state: TargetState, waitForState: Boolean = true) {
        val repo = TargetsRepository(
            Pi(listOf(state)),
            { Requester("me", "My phone") },
            InMemoryTargetColours(),
            scope,
            words = ContextTargetWords(context),
        )
        compose.setContent { TotumTheme { RemoteQueue(repo, if (waitForState) "lg-tv" else "unknown") } }
        runBlocking { repo.refresh("test") }
        compose.waitForIdle()
    }

    private val tv = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        entries = listOf(TargetEntry(item("a")), TargetEntry(item("b"))),
        at = 0,
        playing = true,
    )

    @Test
    fun aDevicesQueueWearsTheSameTitleAsThePhonesAndOffersOnlyJump() {
        show(tv)

        compose.onNodeWithText(context.getString(R.string.queue_title)).assertIsDisplayed()
        compose.onNodeWithTag(JUMP_TO_PLAYING_TAG).assertIsDisplayed()
    }

    @Test
    fun aDeviceWithNothingCurrentKeepsTheTitleAndHasNoJump() {
        show(tv.copy(at = -1, playing = false))

        compose.onNodeWithText(context.getString(R.string.queue_title)).assertIsDisplayed()
        assertEquals(
            0,
            compose.onAllNodesWithContentDescription(context.getString(R.string.queue_jump_to_playing))
                .fetchSemanticsNodes().size,
        )
    }

    @Test
    fun aDeviceThatHasNotAnsweredYetStillShowsTheTitle() {
        show(tv, waitForState = false)

        compose.onNodeWithText(context.getString(R.string.queue_title)).assertIsDisplayed()
    }
}
