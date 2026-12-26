package com.dewijones92.totum.ui.playlist

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.playlist.SharingTestDevice
import com.dewijones92.totum.data.playlist.SharingTestDevice.Companion.episode
import com.dewijones92.totum.data.playlist.TestPi
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.playlists.CopiesOfFiles
import com.dewijones92.totum.playlists.SharedPlaylists
import com.dewijones92.totum.playlists.SharingMoments
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.ui.settings.SettingsScreen
import com.dewijones92.totum.ui.waitForNode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/** The real pages of a phone whose playlists are shared with a tablet, through a made-up Pi. */
class SharedPlaylistsPageTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val pi = TestPi(clock = System.currentTimeMillis())
    private val phone = SharingTestDevice("phone", pi)
    private val tablet = SharingTestDevice("tablet", pi)
    private val scope = mainThreadScope()
    private val container by lazy {
        FakeAppContainer(
            localPlaylistStore = phone.store,
            sharedPlaylists = SharedPlaylists(
                phone.sharing,
                SharingMoments(phone.on, emptyFlow(), emptyFlow(), emptyFlow()),
                CopiesOfFiles(MutableStateFlow(PiKnowledge.NotHeard), flowOf(emptyMap())),
                scope,
                offers = { _, _ -> },
            ).also { it.start() },
        )
    }

    @After
    fun stop() = scope.cancel()

    private fun show(dark: Boolean = false, screen: @Composable () -> Unit) = rule.setContent {
        TotumTheme(darkTheme = dark) {
            ProvidePlayStates(container, onOpenSource = {}) { Surface(Modifier.fillMaxSize()) { screen() } }
        }
    }

    private fun waitFor(text: String) = rule.waitForNode(hasText(text, substring = true), WAIT_MS)

    private suspend fun SharingTestDevice.has(name: String, vararg items: String): PlaylistId =
        store.create(name).also { list -> items.forEach { store.addItem(list, episode(it)) } }

    @Test
    fun aFirstVisitSaysWhatWasJoinedAndThatAllIsTheSame() {
        runBlocking {
            tablet.has("Road trip", "one", "two")
            tablet.has("Cooking", "three")
            tablet.sync()
            phone.has("Road trip", "two", "four")
        }

        show { LocalPlaylistsScreen(container, onBack = {}, onOpen = {}) }

        waitFor("🔄 Same on all your devices · just now")
        waitFor("🔄 1 playlist joined with the one on your other devices")
        waitFor("Cooking")
        waitFor("3 items")
        TestShots.take("shared-playlists-joined")
    }

    @Test
    fun aPlaylistDeletedOnTheTabletIsBroughtBackOnThePhone() {
        runBlocking {
            val road = tablet.has("Road trip", "one", "two")
            tablet.has("Cooking", "three")
            tablet.sync()
            phone.sync()
            phone.sharing.toldJoined()
            tablet.store.delete(road)
            tablet.sync()
        }
        show(dark = true) { LocalPlaylistsScreen(container, onBack = {}, onOpen = {}) }

        waitFor("🗑️ Recently deleted (1)")
        rule.onNodeWithText("🗑️ Recently deleted (1)").performClick()
        waitFor("deleted on the tablet")
        TestShots.take("shared-playlists-recently-deleted")
        rule.onNodeWithText(rule.activity.getString(R.string.bring_back)).performClick()

        rule.waitUntil(WAIT_MS) { runBlocking { phone.shows()["Road trip"] == listOf("one", "two") } }
        rule.waitUntil(WAIT_MS) { runBlocking { phone.waiting() == 0 } }
        runBlocking { tablet.sync() }
        assertEquals(listOf("one", "two"), runBlocking { tablet.shows()["Road trip"] })
    }

    @Test
    fun aFileOfTheTabletIsGreyAndSaysWhereItIs() {
        val list = runBlocking {
            val mixed = tablet.has("Road trip", "one")
            tablet.store.addItem(mixed, aFile())
            tablet.sync()
            phone.sync()
            phone.list("Road trip")
        }

        show { LocalPlaylistDetailScreen(container, list, onBack = {}) }

        waitFor("A song in a file")
        waitFor("📱 Only on the tablet")
        TestShots.take("shared-playlists-file-elsewhere")
    }

    @Test
    fun thePageSaysWhyItIsNotTheSame() {
        runBlocking { phone.has("Road trip", "one") }
        phone.api = null
        show { LocalPlaylistsScreen(container, onBack = {}, onOpen = {}) }
        waitFor("Road trip")
        rule.onNode(hasTestTag(SHARING_SIGN_TAG)).assertDoesNotExist()

        phone.api = pi
        phone.keepCopy = { error("the disk is full") }
        sync()
        waitFor("⚠️ Not shared yet: no copy of your playlists could be saved in Downloads")
        TestShots.take("shared-playlists-no-copy")
        phone.keepCopy = {}
        pi.refusing = TestPi.LOST
        sync()
        waitFor("📴 The Pi does not answer. Your playlists here are as you left them")
        pi.refusing = TestPi.TOO_OLD
        sync()
        waitFor("⏳ Not shared yet: your Pi has to update itself first")
        pi.refusing = null
        sync()
        waitFor("🔄 Same on all your devices")
        pi.refusing = TestPi.LOST
        runBlocking { phone.has("Cooking", "two") }
        sync()
        waitFor("📴 The Pi does not answer. Last the same: just now · 2 changes go to your other devices later")
        TestShots.take("shared-playlists-pi-away")
        phone.on.value = false
        waitFor("⏸️ Not shared with your other devices: it is off in Settings")
    }

    @Test
    fun theSwitchIsInSettingsAndOnByDefault() {
        show { SettingsScreen(container, onBack = {}) }
        val label = rule.activity.getString(R.string.settings_share_playlists)
        waitFor(label)
        val summary = rule.activity.getString(R.string.settings_share_playlists_summary)
        rule.onNodeWithText(summary, useUnmergedTree = true).performScrollTo()
        TestShots.take("shared-playlists-switch")
        assertEquals(true, container.appPreferences.settings.value.sharePlaylists)

        switchBeside(summary).performClick()

        rule.waitUntil(WAIT_MS) { !container.appPreferences.settings.value.sharePlaylists }
    }

    private fun switchBeside(words: String): SemanticsNodeInteraction {
        val height = rule.onNodeWithText(words, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center.y
        val switches = rule.onAllNodes(isToggleable())
        val all = switches.fetchSemanticsNodes().map { abs(it.boundsInRoot.center.y - height) }
        return switches[all.indexOf(all.min())]
    }

    private fun sync() = runBlocking { phone.sync() }

    private fun aFile() = PhoneMediaEntry(
        kind = PhoneMediaKind.AUDIO,
        key = PhoneMediaIds.keyOf("f-1", "/storage/emulated/0/Music/song.m4a"),
        title = "A song in a file",
        path = "/storage/emulated/0/Music/song.m4a",
        uri = "content://x/1",
    ).toPlayableOrNull()!!

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
