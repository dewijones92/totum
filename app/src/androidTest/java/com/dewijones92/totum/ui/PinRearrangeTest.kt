package com.dewijones92.totum.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.pins.InMemoryPinStore
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.RearrangePins
import com.dewijones92.totum.ui.common.pinRearrangeGripTag
import com.dewijones92.totum.ui.common.pinRearrangeRowTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PinRearrangeTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pins = listOf(
        Pin.Album("MPREb_x", "Guitar Recital", null),
        Pin.Show("feed-1", "https://show.test/feed.xml", "The Garden Hour", null),
        Pin.Radio(null, "RD1", "Quiet piano", null),
        Pin.Playlist("PLx", "Songs for a walk", null, music = true),
    )
    private val store = InMemoryPinStore(pins)

    private fun frontFirst() = store.pins.value.asReversed().map { it.title }

    private fun show() = compose.setContent { TotumTheme { Surface { RearrangePins(store) } } }

    private fun actions(pin: Pin): List<CustomAccessibilityAction> =
        compose.onNodeWithTag(pinRearrangeRowTag(pin.key)).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    private fun act(pin: Pin, label: Int) {
        val action = actions(pin).single { it.label == context.getString(label) }
        compose.runOnIdle { assertTrue(action.action()) }
        compose.waitForIdle()
    }

    @Test
    fun theListIsInTheOrderOfTheRowAndEachPinSaysWhatItIs() {
        show()

        val tops = pins.asReversed().map { pin ->
            compose.onNodeWithTag(pinRearrangeRowTag(pin.key)).fetchSemanticsNode().boundsInRoot.top
        }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithTag(pinRearrangeRowTag(pins[0].key)).assert(hasText("💿 Album"))
        TestShots.take("pin-rearrange-list")
    }

    @Test
    fun draggingTheFirstPinsGripMovesItDownTheRow() {
        show()
        val first = pins.last()
        val grip = { compose.onNodeWithTag(pinRearrangeGripTag(first.key), useUnmergedTree = true) }
        val step = pins.asReversed().map { pin ->
            compose.onNodeWithTag(pinRearrangeRowTag(pin.key)).fetchSemanticsNode().boundsInRoot.top
        }.let { it[1] - it[0] }
        compose.mainClock.autoAdvance = false

        grip().performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(FRAME_MS)
        repeat(STEPS) {
            grip().performTouchInput { moveBy(Offset(0f, step * 2 / STEPS)) }
            compose.mainClock.advanceTimeBy(FRAME_MS * 2)
        }
        grip().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(FRAME_MS * SETTLE_FRAMES)

        assertTrue("two rows of travel is about two places: ${frontFirst()}", frontFirst().indexOf(first.title) in 1..3)
        assertEquals("nothing is lost", pins.map { it.key }.toSet(), store.pins.value.map { it.key }.toSet())
    }

    @Test
    fun moveUpAndMoveDownDoTheSameWithoutDragging() {
        show()

        act(pins[2], R.string.pin_move_up)
        assertEquals(listOf("Quiet piano", "Songs for a walk", "The Garden Hour", "Guitar Recital"), frontFirst())

        act(pins[2], R.string.pin_move_down)
        act(pins[2], R.string.pin_move_down)
        assertEquals(listOf("Songs for a walk", "The Garden Hour", "Quiet piano", "Guitar Recital"), frontFirst())
    }

    @Test
    fun theEndsOfferOnlyTheMoveTheyCanMake() {
        show()

        assertEquals(listOf(context.getString(R.string.pin_move_down)), actions(pins.last()).map { it.label })
        assertEquals(listOf(context.getString(R.string.pin_move_up)), actions(pins.first()).map { it.label })
    }

    private companion object {
        const val FRAME_MS = 16L
        const val SETTLE_FRAMES = 30L
        const val STEPS = 20
    }
}
