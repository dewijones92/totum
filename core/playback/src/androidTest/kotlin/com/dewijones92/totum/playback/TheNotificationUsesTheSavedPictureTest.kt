package com.dewijones92.totum.playback

import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.SavedPictureFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

@UnstableApi
@RunWith(AndroidJUnit4::class)
class TheNotificationUsesTheSavedPictureTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "made-up-saved-picture.png")

    @After
    fun forget() {
        SavedPictureFiles.use { null }
        file.delete()
    }

    @Test
    fun aSavedPictureIsLoadedForTheNotificationWithNoServerToAsk() {
        val picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val link = "http://127.0.0.1:1/made-up.png"
        SavedPictureFiles.use { url -> file.takeIf { url == link } }

        val loaded = DataSourceBitmapLoader.Builder(context)
            .setDataSourceFactory(savedPictureFirst(homeServerAware(DefaultDataSource.Factory(context))))
            .build()
            .loadBitmap(Uri.parse(link))
            .get(10, TimeUnit.SECONDS)

        assertEquals(WIDTH to HEIGHT, loaded.width to loaded.height)
    }

    private companion object {
        const val WIDTH = 32
        const val HEIGHT = 18
    }
}
