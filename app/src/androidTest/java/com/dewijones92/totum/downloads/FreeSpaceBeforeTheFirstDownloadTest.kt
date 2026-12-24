package com.dewijones92.totum.downloads

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.playback.PhoneFolders
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FreeSpaceBeforeTheFirstDownloadTest {
    private val real = ApplicationProvider.getApplicationContext<Context>()

    @get:Rule
    val folder = TemporaryFolder(real.cacheDir)

    @Test
    fun aPhoneThatHasDownloadedNothingStillKnowsItsFreeSpace() {
        val fresh = object : ContextWrapper(real) {
            override fun getFilesDir(): File = folder.root
        }

        val free = freeSpaceForDownloads(fresh)

        assertFalse("nothing has been downloaded here", PhoneFolders.downloads(fresh).exists())
        assertTrue("the free space is $free", free != null && free > 0)
    }
}
