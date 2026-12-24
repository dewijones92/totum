package com.dewijones92.totum.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.OUT_OF_DATE_BANNER_TAG
import com.dewijones92.totum.update.AppUpdateInstaller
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

    @Test
    fun anOlderBuildIsToldSoOnEveryTab() {
        shellWith(installed = "0.1.602")

        composeTestRule.onNodeWithText(text(R.string.out_of_date_title)).assertIsDisplayed()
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
    fun aNewerBuildOnThePiShowsTheUpdateAndItsButtonFetchesAndChecksThatRelease() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val apk = HttpUrl.of("https://example.org/v0.1.1265/totum.apk")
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
            check.status,
        )
        try {
            composeTestRule.setContent {
                TotumTheme { AppShell(FakeAppContainer(appUpdate = check, appInstaller = installer)) }
            }
            composeTestRule.onNodeWithTag(OUT_OF_DATE_BANNER_TAG).assertDoesNotExist()

            latest = Release(
                AppVersion.parse("0.1.1265")!!,
                "v0.1.1265",
                HttpUrl.of("https://example.org"),
                null,
                ReleaseApk(apk, null),
            )
            composeTestRule.runOnUiThread {
                runBlocking { check.newerBuildSeen(AppVersion.parse("0.1.1265")!!, "the Pi") }
            }

            composeTestRule.waitUntil(BANNER_MS) {
                composeTestRule.onAllNodesWithTag(OUT_OF_DATE_BANNER_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            val detail = "🆕 You're on v0.1.1255. v0.1.1265 is out."
            val words = composeTestRule.onNodeWithText(detail).assertIsDisplayed()
            val button = composeTestRule.onNodeWithText(text(R.string.out_of_date_download)).assertIsDisplayed()
            val wordsEnd = words.getUnclippedBoundsInRoot().bottom
            val buttonStart = button.getUnclippedBoundsInRoot().top
            assertTrue("the words end at $wordsEnd, the button starts at $buttonStart", buttonStart >= wordsEnd)
            TestShots.take("update-has-a-button")
            button.performClick()

            val built = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            val checked = "the file is version $built, not 0.1.1265"
            composeTestRule.waitUntil(DOWNLOAD_MS) {
                composeTestRule.onAllNodesWithText(checked, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(listOf(apk.value), asked.toList())
        } finally {
            scope.cancel()
            UpdateNotices(context).stopped()
        }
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
        const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
