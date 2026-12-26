package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ATvThatDoesNotConnectIsSaidTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val container = FakeAppContainer()
    private val starts get() = container.nearbyDevices.sends.starts

    private fun fails() {
        val session = Any()
        starts.chosen(TV, "route-tv")
        starts.sessionStarting(session, null)
        starts.failed(session, "code 2278")
    }

    private fun text(id: Int) = compose.activity.getString(id, TV)

    private fun waitFor(id: Int) = compose.waitForNode(hasText(text(id)), WAIT_MS)

    private fun tapTryAgain() =
        compose.onNodeWithText(compose.activity.getString(R.string.cast_start_retry)).performClick()

    private fun theShellWithLetters(times: Float) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, times)) {
                TotumTheme { AppShell(container) }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aFailedStartIsSaidWithTheTvsNameAndTheSecondOneSaysWhatMayHelp() {
        theShellWithLetters(times = 1f)
        val loaded = container.playbackController.state.value

        compose.runOnUiThread { fails() }
        waitFor(R.string.cast_start_failed)
        val said = container.teller.showing.value?.message
        assertTrue("a failure, so nothing that went well cuts it short: $said", said is Message.Failure)
        TestShots.take("a-tv-that-does-not-connect")
        tapTryAgain()
        compose.waitUntil(WAIT_MS) { container.operations.running.value.any { TV in it.subject } }

        compose.runOnUiThread { fails() }
        waitFor(R.string.cast_start_failed_again)
        TestShots.take("a-tv-that-does-not-connect-again")
        assertEquals("this phone is left as it was", loaded, container.playbackController.state.value)
    }

    @Test
    fun aNearbyTvThatDoesNotConnectIsSaidTheSameWayInItsOwnWords() {
        val playback = (container.playbackController as FakePlaybackController).apply { nearbyAnswersAtOnce = false }
        val tv = DiscoveredDevice("dlna-tv", TV, "192.0.2.1", 1600, DiscoveredProtocol.DLNA)
        theShellWithLetters(times = 1f)

        compose.runOnUiThread { container.nearbyDevices.connect(tv) }
        compose.waitUntil(WAIT_MS) { playback.nearbyConnects.size == 1 }
        compose.runOnUiThread { playback.nearbyFails(tv, SAID) }
        compose.waitForNode(hasText(SAID), WAIT_MS)
        TestShots.take("a-nearby-tv-that-does-not-connect")

        tapTryAgain()
        compose.waitUntil(WAIT_MS) { playback.nearbyConnects.size == 2 }
    }

    @Test
    fun atTheLargestLettersBothWordingsAndTheButtonAreWholeOnTheScreen() {
        theShellWithLetters(times = 2f)

        compose.runOnUiThread { fails() }
        waitFor(R.string.cast_start_failed)
        TestShots.take("a-tv-that-does-not-connect-largest-letters")
        tapTryAgain()
        compose.waitUntil(WAIT_MS) { container.operations.running.value.any { TV in it.subject } }

        compose.runOnUiThread { fails() }
        waitFor(R.string.cast_start_failed_again)
        compose.waitForIdle()
        val words = compose.onNodeWithText(text(R.string.cast_start_failed_again)).assertIsDisplayed()
        val scrolls = words.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        assertEquals("every word is there without scrolling", 0f, scrolls)
        compose.onNodeWithText(compose.activity.getString(R.string.cast_start_retry)).assertIsDisplayed()
        TestShots.take("a-tv-that-does-not-connect-again-largest-letters")
    }

    @Test
    fun aStartThatFailedWhileNobodyLookedIsSaidWhenTheAppIsOpenedAgain() {
        compose.setContent { TotumTheme { AppShell(container) } }
        compose.waitForIdle()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        compose.runOnUiThread { fails() }
        assertTrue("it is kept while no screen shows it", starts.toSay.value != null)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        waitFor(R.string.cast_start_failed)
        assertNull("and said once", starts.toSay.value)
        container.teller.putAway(checkNotNull(container.teller.showing.value))
        compose.waitForIdle()
        assertNull("nothing is left of it to say", container.teller.showing.value)
    }

    private companion object {
        const val TV = "Living Room"
        const val SAID = "❌ Living Room: it did not answer within 30 seconds."
        const val WAIT_MS = 15_000L
    }
}
