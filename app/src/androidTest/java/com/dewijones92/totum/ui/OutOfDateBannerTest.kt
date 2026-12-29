package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.UpdateSize
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.BannerActions
import com.dewijones92.totum.ui.common.Fold
import com.dewijones92.totum.ui.common.Folds
import com.dewijones92.totum.ui.common.LocalFolds
import com.dewijones92.totum.ui.common.OUT_OF_DATE_BANNER_TAG
import com.dewijones92.totum.ui.common.OutOfDateBanner
import com.dewijones92.totum.ui.common.foldTag
import com.dewijones92.totum.update.AppUpdateInstaller
import com.dewijones92.totum.update.UpdateInstall
import com.dewijones92.totum.update.UpdateNotices
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class OutOfDateBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun text(id: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun shellWith(installed: String) {
        val latest = Release(
            AppVersion.parse("0.1.603")!!,
            "v0.1.603",
            HttpUrl.of("https://github.com/dewijones92/totum/releases/tag/v0.1.603"),
            null,
        )
        val check = AppUpdateCheck(installed, { ReleaseLookup.Found(latest) })
        runBlocking { check.checkNow("test") }
        composeTestRule.setContent { TotumTheme { AppShell(FakeAppContainer(appUpdate = check)) } }
    }

    private fun openTheBanner() = composeTestRule.onNodeWithTag(foldTag(Fold.UPDATE)).performClick()

    @Test
    fun anOlderBuildIsToldSoOnEveryTab() {
        shellWith(installed = "0.1.602")

        composeTestRule.onNodeWithText(text(R.string.out_of_date_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("🆕 You're on v0.1.602. v0.1.603 is out.").assertDoesNotExist()
        openTheBanner()
        composeTestRule.onNodeWithText("🆕 You're on v0.1.602. v0.1.603 is out.").assertIsDisplayed()
        for (tab in listOf(R.string.destination_podcasts, R.string.destination_queue, R.string.destination_library)) {
            composeTestRule.onNodeWithText(text(tab)).performClick()
            composeTestRule.onNodeWithTag(OUT_OF_DATE_BANNER_TAG).assertIsDisplayed()
        }
    }

    @Test
    fun theLatestBuildShowsNoBanner() {
        shellWith(installed = "0.1.603")

        composeTestRule.onNodeWithTag(OUT_OF_DATE_BANNER_TAG).assertDoesNotExist()
    }

    @Test
    fun aNewerBuildOnThePiShowsTheUpdateAndItsButtonFetchesAndChecksTheReleaseNewestAtTheTap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installed = "0.1.1255"
        var latest = Release(AppVersion.parse(installed)!!, "v$installed", HttpUrl.of("https://example.org"), null)
        val check = AppUpdateCheck(installed, { ReleaseLookup.Found(latest) })
        runBlocking { check.checkNow("at launch") }
        val asked = CopyOnWriteArrayList<String>()
        val scope = mainThreadScope()
        val installer = AppUpdateInstaller(
            context,
            servingThisApp(File(context.packageCodePath), asked),
            Operations(),
            scope,
            check,
        )
        try {
            composeTestRule.setContent {
                TotumTheme { AppShell(FakeAppContainer(appUpdate = check, appInstaller = installer)) }
            }
            composeTestRule.onNodeWithTag(OUT_OF_DATE_BANNER_TAG).assertDoesNotExist()

            latest = downloadable("0.1.1265")
            composeTestRule.runOnUiThread {
                runBlocking { check.newerBuildSeen(AppVersion.parse("0.1.1265")!!, "the Pi") }
            }

            composeTestRule.waitUntil(BANNER_MS) {
                composeTestRule.onAllNodesWithTag(OUT_OF_DATE_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            openTheBanner()
            val detail = "🆕 You're on v0.1.1255. v0.1.1265 is out."
            val words = composeTestRule.onNodeWithText(detail).assertIsDisplayed()
            val button = composeTestRule.onNodeWithText(text(R.string.out_of_date_download)).assertIsDisplayed()
            val wordsEnd = words.getUnclippedBoundsInRoot().bottom
            val buttonStart = button.getUnclippedBoundsInRoot().top
            assertTrue("the words end at $wordsEnd, the button starts at $buttonStart", buttonStart >= wordsEnd)
            TestShots.take("update-has-a-button")
            latest = downloadable("0.1.1270")
            button.performClick()

            val built = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            val checked = "the file is version $built, not 0.1.1270"
            composeTestRule.waitUntil(DOWNLOAD_MS) {
                composeTestRule.onAllNodesWithText(checked, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(listOf("https://example.org/v0.1.1270/totum.apk"), asked.toList())
        } finally {
            scope.cancel()
            UpdateNotices(context).stopped()
        }
    }

    @Test
    fun askingFinishingAndANewerReleaseBesideAReadyOneFitANarrowScreen() {
        val older = downloadable("0.1.1324")
        val tapped = narrowBanners(
            UpdateInstall.Checking(),
            UpdateInstall.Downloading(older, 64, FetchReason.FINISHING),
            UpdateInstall.Ready(older),
        )

        val words = listOf(
            "🔎 Asking GitHub which version is the newest…",
            "⏳ Downloading v0.1.1324… 64%",
            text(R.string.out_of_date_finishing),
            "🆕 v0.1.1352 is out now too.",
        )
        words.forEach { assertFits(it) }
        assertFits("⬇️ Get v0.1.1352").performClick()
        assertFits("📲 Install v0.1.1324").performClick()
        assertEquals(listOf("download", "install"), tapped)
        TestShots.take("update-names-both-versions")
    }

    @Test
    fun noAnswerAndAFailureBesideAReadyOneFitANarrowScreen() {
        val older = downloadable("0.1.1324")
        val tapped = narrowBanners(
            UpdateInstall.Downloading(older, null, FetchReason.NEWEST_KNOWN),
            UpdateInstall.Failed(downloadable("0.1.1352"), "network error", inHand = older),
        )

        val words = listOf(
            "⏳ Downloading v0.1.1324…",
            text(R.string.out_of_date_known_only),
            "❌ v0.1.1352 did not download: network error.",
            "✅ v0.1.1324 is still here, ready to install.",
        )
        words.forEach { assertFits(it) }
        assertFits(text(R.string.out_of_date_retry)).performClick()
        assertFits("📲 Install v0.1.1324").performClick()
        assertEquals(listOf("download", "install"), tapped)
        TestShots.take("update-no-answer-and-failed")
    }

    @Test
    fun foldedEachBannerSaysTheOneThingThatMattersBesideTheButtonForIt() {
        val older = downloadable("0.1.1324")
        val tapped = narrowBanners(
            UpdateInstall.Idle,
            UpdateInstall.Ready(older),
            UpdateInstall.Failed(downloadable("0.1.1352"), "network error", inHand = older),
            folds = Folds(),
        )

        val words = listOf(
            text(R.string.out_of_date_title),
            "🆕 v0.1.1352 is out now too.",
            "❌ v0.1.1352 did not download",
        )
        words.forEach { assertFits(it) }
        assertFits(text(R.string.out_of_date_download_brief)).performClick()
        assertFits(text(R.string.out_of_date_retry)).performClick()
        assertEquals(listOf("download", "download"), tapped)
        TestShots.take("update-folded")
    }

    @Test
    fun howMuchSmallerTheUpdateIsFitsFoldedAndOpen() {
        val folds = Folds()
        val size = UpdateSize(AppVersion.parse("0.1.1352")!!, toFetch = 16_900_000, whole = 54_676_876)
        narrowBanners(UpdateInstall.Idle, folds = folds, size = size)

        assertFits("🆕 v0.1.1352 · 17\u00A0MB instead of 55\u00A0MB")
        TestShots.take("update-smaller-folded")
        composeTestRule.runOnUiThread { folds.set(Fold.UPDATE, true) }
        assertFits("⬇️ Update 0.1.1352 · 17\u00A0MB instead of 55\u00A0MB")
        TestShots.take("update-smaller-open")
    }

    private fun downloadable(version: String) = Release(
        AppVersion.parse(version)!!,
        "v$version",
        HttpUrl.of("https://example.org"),
        null,
        ReleaseApk(HttpUrl.of("https://example.org/v$version/totum.apk"), null),
    )

    private fun narrowBanners(
        vararg states: UpdateInstall,
        folds: Folds = Folds().apply { set(Fold.UPDATE, true) },
        size: UpdateSize? = null,
    ): List<String> {
        val tapped = CopyOnWriteArrayList<String>()
        val status = UpdateStatus.OutOfDate(AppVersion.parse("0.1.1300")!!, downloadable("0.1.1352"))
        val actions = BannerActions(
            download = { tapped += "download" },
            install = { tapped += "install" },
            cancel = { tapped += "cancel" },
            other = { tapped += "other" },
            otherLabel = R.string.out_of_date_obtainium,
        )
        composeTestRule.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalFolds provides folds) {
                    Column(Modifier.width(NARROW).verticalScroll(rememberScrollState())) {
                        states.forEach { OutOfDateBanner(status, it, actions, size = size) }
                    }
                }
            }
        }
        return tapped
    }

    private fun assertFits(words: String): SemanticsNodeInteraction {
        val node = composeTestRule.onNodeWithText(words).performScrollTo().assertIsDisplayed()
        val end = node.getUnclippedBoundsInRoot().right
        assertTrue("\"$words\" ends at $end", end <= NARROW)
        return node
    }

    private fun servingThisApp(file: File, asked: MutableList<String>) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            asked += chain.request().url.toString()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(file.source().buffer().asResponseBody(APK_TYPE.toMediaType(), file.length()))
                .build()
        }
        .build()

    private companion object {
        const val BANNER_MS = 10_000L
        const val DOWNLOAD_MS = 90_000L
        val NARROW = 320.dp
        const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
