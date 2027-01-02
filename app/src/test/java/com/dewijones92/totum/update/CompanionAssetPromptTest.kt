package com.dewijones92.totum.update

import android.content.Context
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.UpdateStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionAssetPromptTest {

    private fun release(version: String, tag: String = "browser") = Release(
        version = requireNotNull(AppVersion.parse(version)),
        tag = tag,
        page = HttpUrl.of("https://example.org/$tag"),
        publishedAt = null,
        apk = ReleaseApk(HttpUrl.of("https://example.org/$tag-$version.apk"), 99_000_000),
    )

    private fun fakeAsset(
        id: String = "totum-browser",
        title: String = "Totum Browser",
        emoji: String = "🌐",
        installed: String? = null,
        status: UpdateStatus = UpdateStatus.NotChecked,
        install: UpdateInstall = UpdateInstall.Idle,
    ) = FakeCompanionAsset(id, title, emoji, installed, status, install)

    @Test
    fun `missing companion asset prompts once and Later suppresses re-prompt for same version`() {
        val store = InMemoryCompanionAssetPromptStore()
        val newest = release("0.1.7")
        val asset = fakeAsset(
            installed = null,
            status = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0")), newest),
        )
        val prompts = CompanionAssetPrompts(listOf(asset), store)

        val first = prompts.judge(kidLocked = false, mainUpdateShowing = false)
        assertTrue(first is CompanionAssetDecision.Prompt)
        val offer = (first as CompanionAssetDecision.Prompt).offer
        assertEquals("totum-browser", offer.assetId)
        assertFalse(offer.isUpdate)
        assertFalse(offer.readyToInstall)

        prompts.dismissLater(offer)
        val afterLater = prompts.judge(kidLocked = false, mainUpdateShowing = false)
        assertTrue(afterLater is CompanionAssetDecision.Quiet)
        assertTrue((afterLater as CompanionAssetDecision.Quiet).reason.contains("Later"))
    }

    @Test
    fun `newer release re-prompts after Later was chosen for an older version`() {
        val store = InMemoryCompanionAssetPromptStore()
        val v7 = release("0.1.7")
        val asset = fakeAsset(
            installed = "0.1.6",
            status = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0.1.6")), v7),
        )
        val prompts = CompanionAssetPrompts(listOf(asset), store)

        val first = prompts.judge(kidLocked = false, mainUpdateShowing = false) as CompanionAssetDecision.Prompt
        assertTrue(first.offer.isUpdate)
        assertEquals("0.1.6", first.offer.installedVersion)
        prompts.dismissLater(first.offer)
        assertTrue(prompts.judge(kidLocked = false, mainUpdateShowing = false) is CompanionAssetDecision.Quiet)

        val v8 = release("0.1.8")
        asset.status.value = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0.1.6")), v8)
        val next = prompts.judge(kidLocked = false, mainUpdateShowing = false)
        assertTrue(next is CompanionAssetDecision.Prompt)
        assertEquals(v8, (next as CompanionAssetDecision.Prompt).offer.release)
    }

    @Test
    fun `up-to-date asset stays quiet`() {
        val v7 = requireNotNull(AppVersion.parse("0.1.7"))
        val asset = fakeAsset(installed = "0.1.7", status = UpdateStatus.UpToDate(v7, v7))
        val prompts = CompanionAssetPrompts(listOf(asset), InMemoryCompanionAssetPromptStore())

        val decision = prompts.judge(kidLocked = false, mainUpdateShowing = false)
        assertTrue(decision is CompanionAssetDecision.Quiet)
    }

    @Test
    fun `kid lock suppresses prompt without dismissing it`() {
        val store = InMemoryCompanionAssetPromptStore()
        val newest = release("0.1.7")
        val asset = fakeAsset(
            installed = null,
            status = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0")), newest),
        )
        val prompts = CompanionAssetPrompts(listOf(asset), store)

        val locked = prompts.judge(kidLocked = true, mainUpdateShowing = false)
        assertTrue(locked is CompanionAssetDecision.Quiet)
        assertTrue((locked as CompanionAssetDecision.Quiet).reason.contains("kid lock"))

        val unlocked = prompts.judge(kidLocked = false, mainUpdateShowing = false)
        assertTrue(unlocked is CompanionAssetDecision.Prompt)
    }

    @Test
    fun `yields cleanly while the main Totum app-update prompt is showing`() {
        val newest = release("0.1.7")
        val asset = fakeAsset(
            installed = null,
            status = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0")), newest),
        )
        val prompts = CompanionAssetPrompts(listOf(asset), InMemoryCompanionAssetPromptStore())

        val yielded = prompts.judge(kidLocked = false, mainUpdateShowing = true)
        assertTrue(yielded is CompanionAssetDecision.Quiet)
        assertTrue((yielded as CompanionAssetDecision.Quiet).reason.contains("main Totum"))

        val cleared = prompts.judge(kidLocked = false, mainUpdateShowing = false)
        assertTrue(cleared is CompanionAssetDecision.Prompt)
    }

    @Test
    fun `active download stays quiet and ready APK marks offer readyToInstall`() {
        val newest = release("0.1.7")
        val asset = fakeAsset(
            installed = null,
            status = UpdateStatus.OutOfDate(requireNotNull(AppVersion.parse("0")), newest),
            install = UpdateInstall.Downloading(newest, 42),
        )
        val prompts = CompanionAssetPrompts(listOf(asset), InMemoryCompanionAssetPromptStore())

        assertTrue(prompts.judge(kidLocked = false, mainUpdateShowing = false) is CompanionAssetDecision.Quiet)

        asset.install.value = UpdateInstall.Ready(newest)
        val ready = prompts.judge(kidLocked = false, mainUpdateShowing = false) as CompanionAssetDecision.Prompt
        assertTrue(ready.offer.readyToInstall)
    }

    @Test
    fun `checkAll checks every companion asset and advances revision`() = runTest {
        val first = fakeAsset(id = "asset-a", title = "Asset A")
        val second = fakeAsset(id = "asset-b", title = "Asset B")
        val prompts = CompanionAssetPrompts(listOf(first, second), InMemoryCompanionAssetPromptStore())

        prompts.checkAll("app opened")

        assertEquals(1, first.checks)
        assertEquals(1, second.checks)
        assertEquals(1, prompts.revision.value)
        assertEquals("asset-a,asset-b", prompts.diagnostics()["companionPrompt.assets"])
    }

    private class FakeCompanionAsset(
        override val id: String,
        override val title: String,
        override val emoji: String,
        var installed: String?,
        initialStatus: UpdateStatus,
        initialInstall: UpdateInstall,
    ) : CompanionAsset {
        override val status = MutableStateFlow(initialStatus)
        override val install = MutableStateFlow(initialInstall)
        var checks = 0

        override fun installedVersion(): String? = installed

        override suspend fun checkForOffer() {
            checks++
        }

        override fun startGet(from: Context, release: Release) = Unit
    }
}
