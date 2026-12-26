package com.dewijones92.totum.kids

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso.closeSoftKeyboard
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.diagnostics.quick.captureWindow
import com.dewijones92.totum.ownvoice.NoMicrophone
import com.dewijones92.totum.ownvoice.OwnRecordings
import com.dewijones92.totum.ownvoice.OwnVoice
import com.dewijones92.totum.ownvoice.StandInMicrophone
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.TopLayers
import com.dewijones92.totum.ui.kids.CutTheFace
import com.dewijones92.totum.ui.kids.DriverChoices
import com.dewijones92.totum.ui.kids.KIDS_CUT_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRIVER_ANIMAL_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRIVER_FORGET_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRIVER_NAME_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kids.rememberRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.io.File

class DriverPageTest {
    @get:Rule
    val compose = createComposeRule()

    private var container = FakeAppContainer()
    private val driver get() = container.kidsCorner.driver.seen.value.driver
    private var view: View? = null

    private fun show() = compose.setContent {
        view = LocalView.current
        TotumTheme(darkTheme = false) {
            Box {
                KidsCornerScreen(container, onBack = {})
                TopLayers(container, still = false) {}
            }
        }
    }

    private fun touch(tag: String) {
        compose.onNodeWithTag(KIDS_PAGE_TAG)
            .performScrollToNode(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, KIDS_DRIVER_NAME_TAG))
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun picture() = runBlocking(Dispatchers.Main) { captureWindow(checkNotNull(view)) }

    @Test
    fun aNameAndAnAnimalAreSetAndDeletedWithOneTap() {
        show()
        touch(KIDS_DRIVER_NAME_TAG)
        compose.onNodeWithTag(KIDS_DRIVER_NAME_TAG).performTextInput(MADE_UP_NAME)
        closeSoftKeyboard()
        touch("${KIDS_DRIVER_ANIMAL_TAG}🦖")
        assertEquals(Driver(MADE_UP_NAME, Face.ANIMAL, "🦖"), driver)
        TestShots.take("kids-driver-page")
        compose.onNodeWithTag(KIDS_PAGE_TAG)
            .performScrollToNode(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, KIDS_DRIVER_FORGET_TAG))
        compose.onNodeWithTag(KIDS_DRIVER_FORGET_TAG).performClick()
        assertEquals(Driver(), driver)
    }

    @Test
    fun theSameTapDeletesTheRecordedHello() {
        val folder = File.createTempFile("a-made-up-hello", null).apply { delete() }.apply { mkdirs() }
        val hello = File(folder, OwnRecordings.nameOf(Driver.HELLO))
        hello.writeBytes(StandInMicrophone.aMadeUpWord())
        val own = OwnVoice(
            OwnRecordings(folder),
            NoMicrophone,
            NobodyElseSounds,
            locked = MutableStateFlow(false),
            alarmRings = emptyFlow(),
            scope = MainScope(),
        )
        container = FakeAppContainer(ownVoice = own)
        assertEquals("there is no hello to delete", setOf(Driver.HELLO), own.kept.value)
        show()
        compose.runOnIdle { container.kidsCorner.driver.change { it.named(MADE_UP_NAME) } }
        touch(KIDS_DRIVER_FORGET_TAG)
        assertEquals(Driver(), driver)
        assertEquals(emptySet<Clip>(), own.kept.value)
        assertFalse("the recording is still on the phone", hello.exists())
        folder.deleteRecursively()
    }

    @Test
    fun theGrownUpIsToldWhenThePhoneCannotSaveTheName() {
        val inTheWay = File.createTempFile("not-a-folder", null)
        val kept = KeptDriver(inTheWay, writer = Dispatchers.Main).also { runBlocking { it.open() } }
        compose.setContent {
            TotumTheme(darkTheme = false) {
                Surface { DriverChoices(kept, rememberRecorder(container.kidsCorner, container.ownVoice)) }
            }
        }
        compose.onNodeWithText(TOLD, substring = true).assertDoesNotExist()
        compose.onNodeWithTag(KIDS_DRIVER_NAME_TAG).performTextInput(MADE_UP_NAME)
        closeSoftKeyboard()
        compose.waitUntil(A_WHILE_MS) { kept.notKept.value }
        compose.onNodeWithText(TOLD, substring = true).assertIsDisplayed()
        TestShots.take("kids-driver-not-kept")
        inTheWay.delete()
    }

    @Test
    fun aReportTakesNoPictureOfAName() = noPictureWith { it.named(MADE_UP_NAME) }

    @Test
    fun aReportTakesNoPictureOfAFaceWithoutAName() = noPictureWith { it.drawnAs("🦖") }

    @Test
    fun aReportTakesNoPictureOfAPhotoWithoutAName() = noPictureWith(Driver::photographed)

    private fun noPictureWith(change: (Driver) -> Driver) {
        show()
        compose.waitForIdle()
        assertNotNull("without a driver a picture is taken as before", picture())
        compose.runOnIdle { container.kidsCorner.driver.change(change) }
        compose.waitForIdle()
        assertNull("the grown-up's page is in the picture", picture())
        compose.runOnIdle { container.kidsCorner.start("test") }
        compose.waitForIdle()
        assertNull("the games are in the picture", picture())
        container.kidLock.unlock("test")
        compose.runOnIdle { container.kidsCorner.driver.forget() }
        compose.waitForIdle()
        assertNotNull("pictures stay off for good", picture())
    }

    @Test
    fun aPhotoIsCutToAFace() {
        val photo = drawnFace()
        var cut by mutableStateOf<Pair<Int, Int>?>(null)
        compose.setContent {
            TotumTheme(darkTheme = false) { CutTheFace(photo, onCut = { cut = it.width to it.height }, onDrop = {}) }
        }
        TestShots.take("kids-driver-cut")
        compose.onNodeWithTag(KIDS_CUT_TAG).assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(FACE_PIXELS to FACE_PIXELS, cut)
    }

    private companion object {
        const val TOLD = "The phone could not save this change"
        const val A_WHILE_MS = 5_000L
    }
}
