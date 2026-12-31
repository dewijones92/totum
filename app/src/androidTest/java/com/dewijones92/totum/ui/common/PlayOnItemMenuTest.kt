package com.dewijones92.totum.ui.common

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.EmptyNearbyScanner
import com.dewijones92.totum.cast.nearbyDevicesOn
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.IPlayer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.IPlayer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.targets.InMemoryPlayOn
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.cast.LocalNearbyDevices
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.ui.queue.PLAY_ON_OPTION_PREFIX
import com.dewijones92.totum.ui.queue.PLAY_ON_UNREACHABLE_TAG
import com.dewijones92.totum.ui.queue.SWITCH_OFF_PREFIX
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class PlayOnItemMenuTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()

    @After
    fun stop() = scope.cancel()

    private val pi = object : TargetsApi {
        var targets = listOf(
            TargetState(Target("lg-tv", "LG TV", TargetKind.TV), power = TargetPower.ASLEEP),
            TargetState(Target("bar", "Soundbar", TargetKind.SPEAKER)),
        )
        var down = false
        val controlled = CopyOnWriteArrayList<Pair<String, TargetAction>>()

        override suspend fun targets() =
            if (down) HomeAnswer.No("down") else HomeAnswer.Ok(TargetsAnswer(targets))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controlled += id to control.action
            return HomeAnswer.No("unused")
        }
    }

    private val repo = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        scope,
        playOn = InMemoryPlayOn(),
        unmetered = { true },
    )

    private val item = MediaItem(
        id = MediaItemId("ep1"),
        sourceId = SourceId("feed"),
        title = "Episode one",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep1.mp3"),
    )

    private val picked = mutableListOf<Pair<String, String>>()

    private val actions = object : ItemActions {
        override fun queue(items: List<MediaItem>, next: Boolean) = Unit
        override fun addToPlaylist(items: List<MediaItem>) = Unit
        override fun peek(item: MediaItem) = Unit
        override fun download(item: MediaItem, audioOnly: Boolean) = Unit
        override fun deleteDownload(id: MediaItemId) = Unit
        override fun setPlayed(id: MediaItemId, played: Boolean) = Unit
        override fun sourceLink(item: MediaItem): (() -> Unit)? = null
        override val audioMode: Boolean = true
        override fun switchMode(item: MediaItem) = Unit
        override val devices: TargetsRepository = repo
        override fun playOn(item: MediaItem, option: PlayOnOption) {
            picked += item.id.value to option.id
        }
    }

    @Test
    fun theItemMenuOffersEveryDeviceAndPickingOnePlaysThatItemThere() {
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalItemActions provides actions) {
                    MediaItemRow(item = item, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                }
            }
        }
        runBlocking { repo.refresh("test") }
        compose.waitUntil(WAIT_MS) { repo.options.value.size > 1 }
        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.onNodeWithTag(PLAY_ON_SHEET_TAG).performClick()

        compose.onNodeWithTag(PLAY_ON_OPTION_PREFIX + "lg-tv").assertIsDisplayed()
        compose.onNodeWithTag(PLAY_ON_OPTION_PREFIX + "bar").performClick()

        assertEquals(listOf("ep1" to "bar"), picked)
    }

    @Test
    fun aDeviceThatIsOnCanBeSwitchedOffFromTheItemMenuAndASleepingOneIsNotOffered() {
        pi.targets = listOf(
            TargetState(Target("lg-tv", "LG TV", TargetKind.TV), canSwitchOff = true),
            TargetState(Target("bar", "Soundbar"), power = TargetPower.ASLEEP, canSwitchOff = true),
        )
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalItemActions provides actions) {
                    MediaItemRow(item = item, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                }
            }
        }
        runBlocking { repo.refresh("test") }
        compose.waitUntil(WAIT_MS) { repo.options.value.size > 1 }
        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.onNodeWithTag(PLAY_ON_SHEET_TAG).performClick()
        compose.onNodeWithTag(SWITCH_OFF_PREFIX + "bar").assertDoesNotExist()
        TestShots.take("item-menu-switch-off")
        compose.onNodeWithTag(SWITCH_OFF_PREFIX + "lg-tv").performClick()

        compose.waitUntil(WAIT_MS) { pi.controlled.isNotEmpty() }
        assertEquals(listOf("lg-tv" to TargetAction.SWITCH_OFF), pi.controlled)
        assertEquals("nothing plays there for it", emptyList<Pair<String, String>>(), picked)
    }

    @Test
    fun whenNoTvsAreFoundTheItemMenuShowsPlayOnWithReason() {
        val awayRepo = TargetsRepository(
            pi,
            { Requester("me", "My phone") },
            InMemoryTargetColours(),
            scope,
            playOn = InMemoryPlayOn(),
            unmetered = { false },
        )
        runBlocking { awayRepo.refresh("test") }
        val awayActions = object : ItemActions by actions {
            override val devices: TargetsRepository = awayRepo
        }
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalItemActions provides awayActions) {
                    MediaItemRow(item = item, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithTag(PLAY_ON_SHEET_TAG).fetchSemanticsNodes().size)
        compose.onNodeWithTag(PLAY_ON_EMPTY_TAG).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.play_on_no_tvs_found)).assertIsDisplayed()
    }

    @Test
    fun whenVpnBlocksLocalNetworkAndNoTvsAreFoundTheItemMenuSaysSo() {
        val awayRepo = TargetsRepository(
            pi,
            { Requester("me", "My phone") },
            InMemoryTargetColours(),
            scope,
            playOn = InMemoryPlayOn(),
            unmetered = { false },
        )
        runBlocking { awayRepo.refresh("test") }
        val awayActions = object : ItemActions by actions {
            override val devices: TargetsRepository = awayRepo
        }
        val nearby = nearbyDevicesOn(EmptyNearbyScanner(initialVpnBlocking = true), scope)
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(
                    LocalItemActions provides awayActions,
                    LocalNearbyDevices provides nearby,
                ) {
                    MediaItemRow(item = item, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(PLAY_ON_EMPTY_TAG).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.play_on_no_tvs_vpn)).assertIsDisplayed()
    }

    @Test
    fun whenHomeIsUnreachableAndNoNearbyTvsExistTheItemMenuSaysHomeDevicesUnreachable() {
        runBlocking { repo.refresh("test") }
        pi.down = true
        runBlocking {
            repo.refresh("test: first failure")
            repo.refresh("test: second failure")
        }
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalItemActions provides actions) {
                    MediaItemRow(item = item, subtitleLines = emptyList(), pillar = MediaKind.PODCAST, onPlay = {})
                }
            }
        }
        compose.waitUntil(WAIT_MS) { repo.homeUnreachable.value && repo.options.value.size == 1 }
        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(PLAY_ON_UNREACHABLE_TAG).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.play_on_home_unreachable)).assertIsDisplayed()
    }

    @Test
    fun anItemThatOpensExternallyHasNoPlayOnEntry() {
        val externalItem = item.copy(
            id = MediaItemId("bbc:m0001234"),
            mediaUrl = IPlayer.episodeUrl("m0001234"),
        )
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalItemActions provides actions) {
                    MediaItemRow(
                        item = externalItem,
                        subtitleLines = emptyList(),
                        pillar = MediaKind.VIDEO,
                        onPlay = {},
                    )
                }
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.queue_menu)).performClick()
        compose.waitForIdle()
        Thread.sleep(SETTLE_MS)

        assertEquals(0, compose.onAllNodesWithTag(PLAY_ON_SHEET_TAG).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag(PLAY_ON_EMPTY_TAG).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag(PLAY_ON_UNREACHABLE_TAG).fetchSemanticsNodes().size)
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val SETTLE_MS = 500L
    }
}
