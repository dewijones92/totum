package com.dewijones92.totum.ui.common

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.update.CompanionAsset
import com.dewijones92.totum.update.CompanionAssetPrompts
import com.dewijones92.totum.update.InMemoryCompanionAssetPromptStore
import com.dewijones92.totum.update.UpdateInstall
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CompanionAssetDialogTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun browserRelease(version: String) = Release(
        version = requireNotNull(AppVersion.parse(version)),
        tag = "browser",
        page = HttpUrl.of("https://example.org/browser"),
        publishedAt = null,
        apk = ReleaseApk(HttpUrl.of("https://example.org/totum-browser-arm64.apk"), 99_385_013),
    )

    private fun showHost(prompts: CompanionAssetPrompts, kidLock: KidLock = KidLock()) {
        compose.setContent {
            TotumTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        CompanionAssetPromptHost(prompts = prompts, kidLock = kidLock)
                    }
                }
            }
        }
    }

    @Test
    fun missingCompanionAssetPromptsAndDownloadTriggersExistingSeam() {
        val newest = browserRelease("0.1.7")
        val asset = RecordingCompanionAsset(
            installed = null,
            initialStatus = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0")), newest),
        )
        val prompts = CompanionAssetPrompts(
            assets = listOf(asset),
            store = InMemoryCompanionAssetPromptStore(),
            checkOnLaunch = false,
        )

        showHost(prompts)

        compose.onNodeWithTag(COMPANION_ASSET_PROMPT_TAG).assertIsDisplayed()
        compose.onNodeWithText("🌐 Totum Browser is ready to download").assertIsDisplayed()
        compose.onNodeWithText("ready whenever you need it", substring = true).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.companion_prompt_download)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.companion_prompt_later)).assertIsDisplayed()
        TestShots.take("companion-asset-prompt", withoutToasts = true)

        compose.onNodeWithTag(COMPANION_ASSET_GET_TAG).performClick()
        compose.waitForIdle()
        assertEquals(listOf(newest), asset.started)
        compose.onAllNodesWithTag(COMPANION_ASSET_PROMPT_TAG).assertCountEquals(0)
    }

    @Test
    fun laterRemembersVersionAndNewerReleasePromptsAgain() {
        val v7 = browserRelease("0.1.7")
        val asset = RecordingCompanionAsset(
            installed = "0.1.6",
            initialStatus = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0.1.6")), v7),
        )
        val store = InMemoryCompanionAssetPromptStore()
        val prompts = CompanionAssetPrompts(
            assets = listOf(asset),
            store = store,
            checkOnLaunch = false,
        )

        showHost(prompts)

        compose.onNodeWithText("🌐 Totum Browser has an update").assertIsDisplayed()
        compose.onNodeWithTag(COMPANION_ASSET_LATER_TAG).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(COMPANION_ASSET_PROMPT_TAG).assertCountEquals(0)
        assertEquals("browser:0.1.7", store.dismissedVersion("totum-browser"))

        val v8 = browserRelease("0.1.8")
        compose.runOnUiThread {
            asset.status.value = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0.1.6")), v8)
        }
        compose.waitForIdle()
        compose.onNodeWithTag(COMPANION_ASSET_PROMPT_TAG).assertIsDisplayed()
        compose.onNodeWithText("0.1.8", substring = true).assertIsDisplayed()
    }

    @Test
    fun kidLockSuppressesCompanionPromptUntilUnlocked() {
        val newest = browserRelease("0.1.7")
        val asset = RecordingCompanionAsset(
            installed = null,
            initialStatus = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0")), newest),
        )
        val prompts = CompanionAssetPrompts(
            assets = listOf(asset),
            store = InMemoryCompanionAssetPromptStore(),
            checkOnLaunch = false,
        )
        val lock = KidLock().apply { lock("a test") }

        showHost(prompts, kidLock = lock)

        compose.onAllNodesWithTag(COMPANION_ASSET_PROMPT_TAG).assertCountEquals(0)
        compose.runOnUiThread { lock.unlock("a test") }
        compose.waitForIdle()
        compose.onNodeWithTag(COMPANION_ASSET_PROMPT_TAG).assertIsDisplayed()
    }

    private class RecordingCompanionAsset(
        private val installed: String?,
        initialStatus: UpdateStatus,
    ) : CompanionAsset {
        override val id: String = "totum-browser"
        override val title: String = "Totum Browser"
        override val emoji: String = "🌐"
        override val status = MutableStateFlow(initialStatus)
        override val install = MutableStateFlow<UpdateInstall>(UpdateInstall.Idle)
        val started = mutableListOf<Release>()

        override fun installedVersion(): String? = installed

        override suspend fun checkForOffer() = Unit

        override fun startGet(from: Context, release: Release) {
            started += release
        }
    }
}
