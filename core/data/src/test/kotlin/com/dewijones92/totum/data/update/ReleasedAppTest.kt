package com.dewijones92.totum.data.update

import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReleasedAppTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val tablet = checkNotNull(ReleasedApp.browserFor(listOf("arm64-v8a", "armeabi-v7a")))
    private val reply = """{"tag_name":"browser","name":"Totum Browser 0.1.1400","assets":[
        {"name":"totum-browser-arm32.apk","browser_download_url":"https://example.org/32","size":32},
        {"name":"totum-browser-arm64.apk","browser_download_url":"https://example.org/64","size":64,
        "digest":"sha256:AB12"}]}"""

    @Test
    fun `each chip gets its own browser, and a chip without one gets none`() {
        assertEquals("totum-browser-arm64.apk", tablet.apkName)
        assertEquals("totum-browser-arm32.apk", ReleasedApp.browserFor(listOf("armeabi-v7a"))?.apkName)
        assertNull(ReleasedApp.browserFor(listOf("x86_64")))
    }

    @Test
    fun `the browser's version is read from its release's name`() {
        val release = checkNotNull(releaseFrom(reply, TOTUM_REPOSITORY, tablet))
        assertEquals("0.1.1400", release.version.toString())
        assertEquals(64L, release.apk?.sizeBytes)
        assertEquals("ab12", release.apk?.sha256)
        assertEquals("Totum Browser 0.1.1400", release.apkDownload()?.item?.title)
        assertNull(releaseFrom(reply, TOTUM_REPOSITORY, ReleasedApp.TOTUM))
        assertNull(releaseFrom("""{"tag_name":"browser","name":"nothing yet"}""", TOTUM_REPOSITORY, tablet))
    }

    @Test
    fun `it is asked for by its own tag`() = runBlocking {
        val asked = mutableListOf<String>()
        val fetcher = HttpTextFetcher { url ->
            asked += url.value
            FetchResult.Success(reply)
        }
        val found = GitHubLatestRelease(fetcher, app = tablet).byTag(ReleasedApp.BROWSER_TAG)
        assertTrue(found is ReleaseLookup.Found)
        assertTrue(asked.single().endsWith("/releases/tags/browser"))
    }

    @Test
    fun `a half downloaded browser is known again by its card`() {
        val release = checkNotNull(releaseFrom(reply, TOTUM_REPOSITORY, tablet))
        val files = UpdateFiles({ temp.root }, tablet) { _, _ -> ApkVerdict.Genuine }
        assertEquals("totum-browser-arm64-0.1.1400.apk", files.apkOf(release).name)
        files.remember(release)
        files.apkOf(release).writeBytes(ByteArray(3))
        assertEquals(release, files.held().single().release)
    }

    @Test
    fun `while its file is newer than its name it is being replaced, not genuine and not a forgery`() {
        val release = checkNotNull(releaseFrom(reply, TOTUM_REPOSITORY, tablet))
        val expected = ApkFacts("com.dewijones92.totum.browser", null, setOf("aa11"))
        fun verdictOn(version: String?, signers: Set<String> = setOf("aa11")) =
            judgeApk(expected.copy(versionName = version, signers = signers), expected, release)

        assertEquals(ApkVerdict.Genuine, verdictOn("0.1.1400"))
        assertEquals(ApkVerdict.BeingReplaced("0.1.1401"), verdictOn("0.1.1401"))
        assertTrue(verdictOn(null) is ApkVerdict.Refused)
        assertTrue(verdictOn("0.1.1401", setOf("cc33")) is ApkVerdict.Refused)
    }

    @Test
    fun `a half of an older browser is never finished, since its file is gone from the release`() {
        val newest = checkNotNull(releaseFrom(reply, TOTUM_REPOSITORY, tablet))
        val older = newest.copy(version = checkNotNull(AppVersion.parse("0.1.1390")))
        val held = listOf(HeldUpdate(older, bytes = 60, whole = false))
        val installed = checkNotNull(AppVersion.parse("0.1.1300"))
        assertEquals(newest, chooseUpdate(installed, newest, true, held, null).release)
    }

    @Test
    fun `once it is installed there is nothing newer`() = runBlocking {
        var installed = "0"
        val release = checkNotNull(releaseFrom(reply, TOTUM_REPOSITORY, tablet))
        val check = AppUpdateCheck({ ReleaseLookup.Found(release) }) { installed }
        assertTrue(check.checkNow("test") is UpdateStatus.OutOfDate)
        installed = "0.1.1400"
        assertTrue(check.checkNow("test") is UpdateStatus.UpToDate)
    }
}
