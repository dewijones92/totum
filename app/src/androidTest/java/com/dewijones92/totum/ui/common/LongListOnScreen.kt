package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** The long list of the page on screen, scrolled with a finger as a person does it. */
internal class LongListOnScreen(private val compose: ComposeTestRule) {

    fun list(): SemanticsNodeInteraction = compose.onAllNodes(
        hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
    ).onFirst()

    val top: Float get() = list().fetchSemanticsNode().positionInRoot.y

    /** Which row is first in the list. A lazy list counts 500 for each row above it. */
    fun firstRow(): Int {
        val range = list().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        return (range.value() / COUNTED_PER_ROW).toInt()
    }

    fun swipeOn() {
        list().performTouchInput { swipeUp(startY = height * LOW, endY = height * HIGH) }
        compose.waitForIdle()
    }

    fun swipeToRow(row: Int) {
        repeat(MOST_SWIPES) { if (firstRow() < row) swipeOn() }
    }

    /** Slowly, and at rest before the finger lifts, so that nothing goes on scrolling by itself. */
    fun scrollUpALittle() {
        list().performTouchInput {
            down(Offset(centerX, height * MIDDLE))
            repeat(STEPS) { moveBy(Offset(0f, height * (LOW - MIDDLE) / STEPS)) }
            advanceEventTime(REST_MS)
            up()
        }
        compose.waitForIdle()
    }

    fun theWholeOf(tag: String): Boolean {
        val node = placed(tag).firstOrNull() ?: return false
        return node.size.height > 0 && node.boundsInRoot.height >= node.size.height - NEAR_PX
    }

    /** Drawn nowhere, whether the list still keeps it or not. */
    fun nothingOf(tag: String): Boolean = placed(tag).all { it.boundsInRoot.height < NEAR_PX }

    /** Without what a lazy list only made ready: that has a size, but no place on the screen. */
    private fun placed(tag: String): List<SemanticsNode> =
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().filter { it.layoutInfo.isPlaced }

    companion object {
        const val NEAR_PX = 2f
        private const val COUNTED_PER_ROW = 500
        private const val MOST_SWIPES = 40
        private const val STEPS = 10
        private const val REST_MS = 300L
        private const val LOW = 0.85f
        private const val MIDDLE = 0.4f
        private const val HIGH = 0.15f
    }
}

internal val SemanticsNode.top: Float get() = positionInRoot.y
internal val SemanticsNode.bottom: Float get() = positionInRoot.y + size.height

@Composable
internal fun OnASmallScreenWithLargeLetters(content: @Composable () -> Unit) {
    DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 640.dp))) {
        val large = Density(LocalDensity.current.density, fontScale = 2f)
        CompositionLocalProvider(LocalDensity provides large, content)
    }
}

/** A page whose headers slide, whatever the emulator says about animations. */
@Composable
internal fun WithHeadersThatSlide(slide: Boolean = true, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHeadersFixed provides !slide) {
        BelowTheStatusBar { HeaderScrollHost("test", content = content) }
    }
}

/** Where the shell puts every page. Without it the clock lies over what stays at the top, which no phone shows. */
@Composable
internal fun BelowTheStatusBar(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) { content() }
}
