package com.dewijones92.totum.dailyalarms

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheRingScreenHasRoomForItsButtonsTest {

    @get:Rule
    val compose = createComposeRule()

    private var pxPerDp = 1f

    private fun ringOn(widthDp: Int, heightDp: Int, fontScale: Float) {
        compose.setContent {
            pxPerDp = LocalWindowInfo.current.containerSize.width / widthDp.toFloat()
            CompositionLocalProvider(LocalDensity provides Density(pxPerDp, fontScale)) {
                TotumTheme(darkTheme = false) {
                    Box(Modifier.size(widthDp.dp, heightDp.dp).testTag(SCREEN)) {
                        Surface(Modifier.fillMaxSize()) {
                            RingPage("07:30", "Take the bins out") {
                                Button(onClick = {}, Modifier.fillMaxWidth().height(96.dp).testTag(DISMISS)) {
                                    Text("Dismiss")
                                }
                                Spacer(Modifier.height(16.dp))
                                OutlinedButton(onClick = {}, Modifier.fillMaxWidth().height(64.dp).testTag(SNOOZE)) {
                                    Text("Snooze 10 min")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag).fetchSemanticsNode()
    private fun heightOf(tag: String): Float = node(tag).size.height / pxPerDp
    private fun SemanticsNode.bottom(): Float = positionInRoot.y + size.height

    @Test
    fun sidewaysBothButtonsShowAtFullHeightWithoutScrolling() {
        ringOn(widthDp = 800, heightDp = 360, fontScale = 2f)

        assertEquals(96f, heightOf(DISMISS), 1f)
        assertEquals(64f, heightOf(SNOOZE), 1f)
        assertTrue("Snooze runs off the screen", node(SNOOZE).bottom() <= node(SCREEN).bottom())
        TestShots.take("alarm-ring-sideways")
    }

    @Test
    fun uprightOnASmallScreenDismissShowsAndNothingIsSquashed() {
        ringOn(widthDp = 360, heightDp = 640, fontScale = 2f)

        assertEquals(96f, heightOf(DISMISS), 1f)
        assertEquals(64f, heightOf(SNOOZE), 1f)
        assertTrue("Dismiss runs off the screen", node(DISMISS).bottom() <= node(SCREEN).bottom())
    }

    private companion object {
        const val SCREEN = "screen"
        const val DISMISS = "dismiss"
        const val SNOOZE = "snooze"
    }
}
