package com.dewijones92.totum.ui.queue

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.MORE_ACTION_TAG
import com.dewijones92.totum.ui.common.OPERATIONS_STRIP_TAG
import com.dewijones92.totum.ui.common.OUT_OF_DATE_BANNER_TAG
import com.dewijones92.totum.ui.openMore
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** ADR 312: what is above and below the queue leaves room for the queue. */
class ThreeQueueRowsShowAtRestTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private class Pi(val targets: List<TargetState>) : TargetsApi {
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(targets))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
    }

    private val speaker = TargetState(
        Target("speaker", "Kitchen speaker", TargetKind.SPEAKER),
        entries = listOf(TargetEntry(BackupItem("a", "feed", "A song", contentKind = "MUSIC", playbackType = "AUDIO"))),
    )

    private fun queued(n: Int) = PlayableItem(
        MediaItem(
            id = MediaItemId("row$n"),
            sourceId = SourceId("s"),
            title = "Row $n – A made-up programme with a title that is long enough to need a second line",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$n.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun container(update: AppUpdateCheck? = null): FakeAppContainer {
        val pi = Pi(listOf(speaker))
        val container = if (update == null) {
            FakeAppContainer(targetsApi = pi)
        } else {
            FakeAppContainer(targetsApi = pi, appUpdate = update)
        }
        container.playbackQueue.playAll((1..ROWS).map(::queued))
        return container
    }

    @Composable
    private fun OnAPhone(content: @Composable () -> Unit) {
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(WIDTH_DP.dp, HEIGHT_DP.dp))) {
            val pxPerDp = LocalDensity.current.density
            val top = Insets.of(0, (STATUS_BAR_DP * pxPerDp).toInt(), 0, 0)
            val bottom = Insets.of(0, 0, 0, (GESTURE_BAR_DP * pxPerDp).toInt())
            val edges = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), top)
                .setInsets(WindowInsetsCompat.Type.navigationBars(), bottom)
                .build()
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(edges), content)
        }
    }

    private fun openTheQueue(container: FakeAppContainer) {
        compose.setContent { OnAPhone { TotumTheme { AppShell(container) } } }
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        compose.onNodeWithText(context.getString(R.string.destination_queue)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun atLeastThreeWholeRowsShowOnAPhoneWithTheMiniPlayerUp() {
        openTheQueue(container())

        val list = compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes()
            .maxBy { it.boundsInRoot.height }
        val top = list.positionInRoot.y
        val bottom = top + list.size.height
        val rows = compose.onAllNodes(hasText("Row ", substring = true)).fetchSemanticsNodes()
            .filter { it.positionInRoot.y >= top && it.positionInRoot.y + it.size.height <= bottom }
        val heights = rows.map { it.size.height }
        Log.i("dewidebug", "queue-at-rest list=$top-$bottom px whole=${rows.size} heights=$heights")
        TestShots.take("queue-at-rest")

        assertTrue("${rows.size} whole rows between $top and $bottom, tall $heights", rows.size >= WHOLE_ROWS)
    }

    @Test
    fun whatLeftTheTitleRowIsUnderMore() {
        openTheQueue(container())

        compose.openMore()

        listOf(R.string.sort_and_filter, R.string.queue_put_in_order, R.string.queue_clear_all, R.string.ask_action)
            .forEach { compose.onNodeWithText(context.getString(it)).assertExists() }
        TestShots.take("queue-more-menu")
    }

    @Test
    fun anUpdateComingInIsSaidInOnePlace() {
        val latest = Release(
            AppVersion.parse("0.1.603")!!,
            "v0.1.603",
            HttpUrl.of("https://example.org/v0.1.603"),
            null,
        )
        val check = AppUpdateCheck("0.1.602", { ReleaseLookup.Found(latest) })
        runBlocking { check.checkNow("test") }
        val container = container(update = check)
        openTheQueue(container)
        compose.onNodeWithTag(OUT_OF_DATE_BANNER_TAG).assertIsDisplayed()
        TestShots.take("queue-with-an-update-waiting")

        val fetching = container.applicationScope.launch {
            container.operations.track("update", OperationKind.UPDATE, "Totum v0.1.603") { progress ->
                progress.report(step = HALF, steps = WHOLE)
                awaitCancellation()
            }
        }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(OPERATIONS_STRIP_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(OUT_OF_DATE_BANNER_TAG).assertDoesNotExist()
        TestShots.take("queue-with-an-update-coming-in")

        fetching.cancel()
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(OUT_OF_DATE_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(MORE_ACTION_TAG).assertIsDisplayed()
    }

    private companion object {
        const val ROWS = 14
        const val WHOLE_ROWS = 3
        const val WIDTH_DP = 411
        const val HEIGHT_DP = 914
        const val STATUS_BAR_DP = 24
        const val GESTURE_BAR_DP = 24
        const val WAIT_MS = 10_000L
        const val HALF = 50
        const val WHOLE = 100
    }
}
