package com.dewijones92.totum.browser

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.ReleaseSource
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.update.UpdateInstall
import com.dewijones92.totum.update.isFor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class LooksForABrowserTest {
    private var installed = "0"
    private var asked = 0
    private var newest = 7
    private var clock = 0L
    private val source = ReleaseSource {
        asked++
        ReleaseLookup.Found(release(newest))
    }
    private val check = AppUpdateCheck(source, now = { clock }) { installed }
    private val looks = LooksForABrowser(check) { installed }

    private fun release(build: Int) = Release(
        checkNotNull(AppVersion.parse("0.1.$build")),
        "browser",
        HttpUrl.of("https://example.org/browser"),
        null,
    )

    @Test
    fun `the first look asks, and the looks right after it do not`() = runTest {
        looks.look()
        assertEquals(release(7), (check.status.value as UpdateStatus.OutOfDate).latest)
        repeat(3) { looks.look() }
        assertEquals(1, asked)
    }

    @Test
    fun `once it is installed the same version is not offered again`() = runTest {
        looks.look()
        installed = "0.1.7"
        looks.look()
        assertTrue(check.status.value is UpdateStatus.UpToDate)
    }

    @Test
    fun `a browser replaced under the same tag is seen, and an hour of looks asks four times`() = runTest {
        installed = "0.1.7"
        looks.look()
        assertTrue(check.status.value is UpdateStatus.UpToDate)
        newest = 8
        repeat(59) {
            clock += 1.minutes.inWholeMilliseconds
            looks.look()
        }
        assertEquals(release(8), (check.status.value as UpdateStatus.OutOfDate).latest)
        assertEquals(release(7).tag, release(8).tag)
        assertEquals(4, asked)
    }

    @Test
    fun `only the version on the button is handed over to be installed`() {
        val older = UpdateInstall.Ready(release(6))
        assertFalse(older.isFor(release(7)))
        assertTrue(older.isFor(release(6)))
        assertTrue(older.isFor(null))
        assertFalse(UpdateInstall.Idle.isFor(null))
    }
}
