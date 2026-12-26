package com.dewijones92.totum.kids

import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.WhatLeavesThePhone
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_DRIVER_TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch

@OptIn(ExperimentalCoroutinesApi::class)
class DriverOnThePhoneTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.cacheDir, "a-made-up-driver")
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val games = KidsGamesShown(compose)

    @After
    fun tidy() {
        folder.deleteRecursively()
    }

    private fun opened() = KeptDriver(File(folder, "kept"), writer).also { runBlocking { it.open() } }

    private fun files(): Set<String> {
        runBlocking { withContext(writer) {} }
        return File(folder, "kept").list().orEmpty().toSet()
    }

    private fun aPhotoWithItsPlaceAndTime(): File {
        folder.mkdirs()
        val file = File(folder, "photo.jpg")
        file.outputStream().use { drawnFace().compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "12/1,34/1,56/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_DATETIME, "2020:01:02 03:04:05")
            setAttribute(ExifInterface.TAG_MODEL, "a made-up camera")
            saveAttributes()
        }
        return file
    }

    @Test
    fun aPhotoIsKeptSmallAndWithoutItsPlaceAndTime() {
        val photo = aPhotoWithItsPlaceAndTime()
        assertNotNull("the test's photo has no place", ExifInterface(photo.path).getAttribute(PLACE))
        val kept = opened()
        val read = checkNotNull(runBlocking { pickedPhoto(context.contentResolver, Uri.fromFile(photo)) })
        assertTrue(runBlocking { kept.photograph(read.cutTo(Cut(read.width, read.height))) })

        val face = File(folder, "kept/face.webp")
        val hidden = ExifInterface(face.path)
        listOf(PLACE, ExifInterface.TAG_DATETIME, ExifInterface.TAG_MODEL)
            .forEach { assertNull(it, hidden.getAttribute(it)) }
        val bytes = String(face.readBytes(), Charsets.ISO_8859_1)
        assertTrue("something hidden is in it", listOf("EXIF", "Exif", "XMP", "camera").none { it in bytes })
        assertTrue("${face.length()} bytes", face.length() < SMALL_BYTES)
        assertEquals(setOf("driver.json", "face.webp"), files())
        val again = opened().seen.value
        assertEquals(FACE_PIXELS to FACE_PIXELS, again.photo?.let { it.width to it.height })
    }

    @Test
    fun aFileThatIsNoPhotoChangesNothing() {
        folder.mkdirs()
        val nonsense = File(folder, "photo.jpg").apply { writeText("not a photo") }
        assertNull(runBlocking { pickedPhoto(context.contentResolver, Uri.fromFile(nonsense)) })
    }

    @Test
    fun deletingLeavesNoFile() {
        val kept = opened()
        kept.change { it.named(MADE_UP_NAME) }
        runBlocking { kept.photograph(checkNotNull(aDriver().photo)) }
        assertEquals(setOf("driver.json", "face.webp"), files())
        kept.change { it.drawnAs("🐶") }
        assertEquals("the photo stays behind an animal", setOf("driver.json"), files())
        kept.forget()
        assertEquals(emptySet<String>(), files())
        assertEquals(Driver(), opened().seen.value.driver)
    }

    @Test
    fun aPhotoStillBeingWrittenDoesNotComeBackAfterDeleting() {
        val kept = opened()
        val hold = CountDownLatch(1)
        runBlocking {
            launch(writer) { hold.await() }
            val photograph = async { kept.photograph(checkNotNull(aDriver().photo)) }
            yield()
            kept.forget()
            hold.countDown()
            photograph.await()
        }
        assertEquals(emptySet<String>(), files())
        assertEquals(Driver(), kept.seen.value.driver)
        assertEquals(Driver(), opened().seen.value.driver)
    }

    @Test
    fun noReportStateDumpBackupOrLogHasTheNameOrTheFace() {
        val container = (context as TotumApplication).container
        val driver = container.kidsCorner.driver
        runBlocking { driver.open() }
        check(!driver.seen.value.driver.there) { "somebody set a driver; it is not replaced by a test" }
        try {
            driver.change { it.named(MADE_UP_NAME) }
            assertTrue(runBlocking { driver.photograph(checkNotNull(aDriver().photo)) })
            val face = File(context.noBackupFilesDir, "kids-driver/face.webp")
            assertTrue("it is not where Android makes no backup", face.isFile)
            val bytes = face.readBytes()
            val pieces = List(3) { Base64.encodeToString(bytes, bytes.size / 2 + it, A_FEW_BYTES, Base64.NO_WRAP) }
            WhatLeavesThePhone(context, container, "DriverOnThePhoneTest")
                .assertNothingOf(pieces + MADE_UP_NAME + "face.webp" + "driver.json")
        } finally {
            driver.forget()
            compose.waitUntil(A_WHILE_MS) { File(context.noBackupFilesDir, "kids-driver").list().isNullOrEmpty() }
        }
    }

    @Test
    fun theDriverIsOnTheFirstScreenAndInTheEngine() {
        games.show(first = null, driver = aDriver())
        compose.onNodeWithTag(KIDS_DRIVER_TAG).assertIsDisplayed()
        compose.onNodeWithContentDescription(MADE_UP_NAME).assertIsDisplayed()
        games.assertBigEnough(count = 4)
        TestShots.take("kids-driver")
    }

    @Test
    fun anAnimalDrivesInARoundOnANarrowPhone() {
        val fox = DriverSeen(Driver("Maximiliana Rose").drawnAs("🦊"))
        games.show(games.listening.copy(heard = listOf(0, 1)), widthDp = 320, heightDp = 600, driver = fox)
        games.assertBigEnough(count = 6)
        TestShots.take("kids-driver-round")
    }

    @Test
    fun sidewaysAndAtTheLargestLettersTheDriverTakesNoRoomFromTheGames() {
        games.show(first = null, widthDp = 800, heightDp = 360, letters = 2f, driver = aDriver())
        games.assertBigEnough(count = 4)
        compose.onNodeWithTag(KIDS_DRIVER_TAG).assertIsDisplayed()
        TestShots.take("kids-driver-sideways")
    }

    @Test
    fun theLongestNameAtTheLargestLettersShrinksAndLeavesTheFaceFree() {
        val long = Driver().named("Wimmowammowummow").photographed()
        assertEquals(Driver.MOST_LETTERS, long.name.length)
        games.show(first = null, letters = 2f, driver = DriverSeen(long, aDriver().photo))
        games.assertBigEnough(count = 4)
        compose.onNodeWithContentDescription(long.name).assertIsDisplayed()
        TestShots.take("kids-driver-longest-name")
    }

    private companion object {
        const val PLACE = ExifInterface.TAG_GPS_LATITUDE
        const val SMALL_BYTES = 60_000L
        const val A_FEW_BYTES = 48
        const val A_WHILE_MS = 5_000L
    }
}
