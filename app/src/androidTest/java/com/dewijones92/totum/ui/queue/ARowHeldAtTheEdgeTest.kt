package com.dewijones92.totum.ui.queue

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.queue.PHONE_QUEUE
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A row that is held at the edge of the Refine page, by touches on the real clock (ADR 233).
 *
 * Not with a Compose rule like the rest of the page: the reorder library starts the loop that scrolls and gives it its
 * first order a moment later. A rule runs that loop at once, so it finds no order there, ends and is not started again.
 */
class ARowHeldAtTheEdgeTest {

    private val container = FakeAppContainer()
    private val picks get() = container.orderPicks.on(PHONE_QUEUE)

    private fun playable(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = "Item $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(),
    )

    @Test
    fun aFingerThatHoldsStillAtTheEdgeTakesTheRowFurtherThanTheScreen() {
        val rows = (1..LONG).map { "r$it" }
        container.playbackQueue.playAll(listOf(playable("now")))
        container.playbackQueue.enqueueAll(rows.map(::playable))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            val screen = RealScreen(scenario)
            scenario.onActivity {
                it.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
                picks.begin(rows, "a test")
                picks.refine()
            }
            val grip = screen.waitFor(refineGripTag("r1"))
            val list = screen.waitFor(REFINE_ORDER_LIST_TAG)
            val fits = (list.height / screen.waitFor(refineRowTag("r1")).height).toInt()

            screen.press(grip.center)
            screen.moveTo(Offset(grip.center.x, list.bottom - EDGE_DP * screen.pxPerDp))
            until("$fits rows fit, and it goes past them", { picks.numberOf("r1") }) {
                (picks.numberOf("r1") ?: 0) > fits + 2
            }
            screen.letGo()

            val order = picks.ids
            assertEquals("nothing is lost", rows.toSet(), order.toSet())
            screen.press(screen.waitFor(REFINE_ORDER_DONE_TAG).center)
            screen.letGo()
            until("the queue itself has the new order", ::queued) { queued() == listOf("now") + order }
        }
    }

    private fun queued() = container.playbackQueue.state.value.entries.map { it.item.item.id.value }

    private companion object {
        const val LONG = 50
        const val EDGE_DP = 12
    }
}

/** Finds things by their tag and touches them, with nothing but the app's own clock. */
private class RealScreen(private val scenario: ActivityScenario<ComponentActivity>) {
    val pxPerDp: Float = ask { it.resources.displayMetrics.density }
    private var pressedAt = 0L
    private var finger = Offset.Zero

    private fun <T> ask(what: (ComponentActivity) -> T): T {
        var answer: Result<T>? = null
        scenario.onActivity { answer = Result.success(what(it)) }
        return checkNotNull(answer).getOrThrow()
    }

    /** Where it is, once it stands still: a page may be sliding in. */
    fun waitFor(tag: String): Rect {
        var found: Rect? = null
        until("$tag is on the screen") {
            val before = found
            found = ask { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
                val root = content.getChildAt(0) as RootForTest
                root.semanticsOwner.unmergedRootSemanticsNode.tagged(tag)?.boundsInWindow
            }
            found != null && found == before
        }
        return checkNotNull(found)
    }

    private fun SemanticsNode.tagged(tag: String): SemanticsNode? =
        takeIf { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
            ?: children.firstNotNullOfOrNull { it.tagged(tag) }

    fun press(at: Offset) {
        pressedAt = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, at)
    }

    fun moveTo(end: Offset) {
        val step = (end - finger) / STEPS.toFloat()
        repeat(STEPS) {
            SystemClock.sleep(FRAME_MS)
            touch(MotionEvent.ACTION_MOVE, finger + step)
        }
    }

    fun letGo() = touch(MotionEvent.ACTION_UP, finger)

    private fun touch(action: Int, at: Offset) {
        finger = at
        val event = MotionEvent.obtain(pressedAt, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        ask { it.window.decorView.dispatchTouchEvent(event) }
        event.recycle()
    }

    private companion object {
        const val STEPS = 40
        const val FRAME_MS = 16L
    }
}

private fun until(what: String, now: () -> Any? = { "" }, isSo: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + WAIT_MS
    while (!isSo()) {
        assertTrue("not in ${WAIT_MS}ms: $what ${now()}", SystemClock.uptimeMillis() < end)
        SystemClock.sleep(LOOK_EVERY_MS)
    }
}

private const val WAIT_MS = 15_000L
private const val LOOK_EVERY_MS = 50L
