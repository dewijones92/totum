package com.dewijones92.totum.support

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.settings.PlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.Description
import org.junit.runners.model.Statement

class LeavesTheAppAsItFoundTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = (context.applicationContext as TotumApplication).container

    private val probe = PlayableItem(
        MediaItem(
            id = MediaItemId("leaves-the-app-as-it-found-probe"),
            sourceId = SourceId("test"),
            title = "a probe the rule must take out again",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.test/probe.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun aTestThatChangesTheApp() = object : Statement() {
        override fun evaluate() {
            app.playbackQueue.enqueue(probe, local = true)
            app.appPreferences.setPlaybackMode(otherMode())
            app.appPreferences.setGaplessQueue(!app.appPreferences.settings.value.gaplessQueue)
            app.playbackController.setSpeed(if (app.chosenSpeed.value == SPEED) OTHER_SPEED else SPEED)
            app.playbackController.setSkipSilence(!FoundPlaybackChoices.take(context).skipSilence)
        }
    }

    private fun otherMode() =
        PlaybackMode.entries.first { it != app.appPreferences.settings.value.playbackMode }

    private fun run(statement: Statement) = LeavesTheAppAsItFound().apply(statement, Description.EMPTY).evaluate()

    private fun theAppNow() = listOf(
        app.playbackQueue.state.value.entries.map { it.item.item.id },
        app.playbackQueue.state.value.currentIndex,
        app.appPreferences.settings.value,
        FoundPlaybackChoices.take(context),
    )

    @Test
    fun aTestThatChangesTheQueueSettingsAndSavedChoicesLeavesThemAsItFoundThem() {
        val before = theAppNow()

        run(aTestThatChangesTheApp())

        assertEquals(before, theAppNow())
        assertTrue(app.playbackQueue.state.value.entries.none { it.item.item.id == probe.item.id })
    }

    @Test
    fun aFailingTestKeepsItsOwnFailureAndTheAppIsStillPutBack() {
        val before = theAppNow()
        val boom = IllegalStateException("the test's own failure")

        try {
            run(
                object : Statement() {
                    override fun evaluate() {
                        aTestThatChangesTheApp().evaluate()
                        throw boom
                    }
                },
            )
            fail("the failure was swallowed")
        } catch (thrown: IllegalStateException) {
            assertSame(boom, thrown)
        }

        assertEquals(before, theAppNow())
    }

    private companion object {
        const val SPEED = 1.5f
        const val OTHER_SPEED = 1.25f
    }
}
