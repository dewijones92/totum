package com.dewijones92.totum

import android.app.Activity
import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.LinksAnsweredHere
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * A share plays when it is shared, and never again when Android hands the same intent back.
 *
 * Drives `MainActivity` itself, because the call site is where this broke: 0.1.346 and 0.1.514 both
 * replayed an old share over whatever was playing, with a unit-tested rule underneath that was
 * given the wrong input. Asserted from the activity's own `share` lines.
 *
 * The links carry an id of a video's shape, so a share that plays is looked up and reaches the
 * device's real queue through `playNow`. [LinksAnsweredHere] answers the lookup from this device.
 * It used to go to YouTube, which answers CI with 429: one extraction took 54 to 104 s, nothing can
 * interrupt it, and ten runs in December 2026 failed waiting for it.
 */
class ReplayedShareIsIgnoredTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private lateinit var answers: LinksAnsweredHere

    @Before
    fun answerTheLinksHere() {
        answers = LinksAnsweredHere(LINKS)
        Breadcrumbs.clear()
    }

    @After
    fun finishEverything() {
        try {
            finishEveryPlayedShare()
        } finally {
            answers.close()
            instrumentation.runOnMainSync {
                Stage.entries.forEach { stage ->
                    ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage).forEach(Activity::finish)
                }
            }
        }
    }

    private fun finishEveryPlayedShare() {
        val deadline = System.currentTimeMillis() + SHARE_SETTLE_MS
        while (unfinishedShares() && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        val cancelled = runBlocking {
            SharesInFlight.cancelAndJoinAll(
                "the test ended with a share still at work",
                joinWithinMs = SHARE_JOIN_MS,
            )
        }
        if (unfinishedShares() || SharesInFlight.count > 0) {
            val trail = shareTrail()
            val queueTrail = Breadcrumbs.snapshot().filter { it.tag == "queue" }.map { it.message }
            throw AssertionError(
                "${trail.count(::done)} of ${trail.count(::played)} played share(s) said " +
                    "'${MainActivity.SHARE_DONE}' after ${SHARE_SETTLE_MS}ms and $cancelled cancelled, with " +
                    "${SharesInFlight.count} still in flight, so their queue work may still change the queue " +
                    "after the test. Share trail: $trail. Queue trail: ${queueTrail.takeLast(QUEUE_LINES_SHOWN)}",
            )
        }
        assertNoShareAskedYouTube()
    }

    /** Without this, moving the app's store of lookups would quietly put the live extraction back. */
    private fun assertNoShareAskedYouTube() {
        val lookedUp = Breadcrumbs.snapshot().filter { it.tag == "resolve" }.map { it.message }
        shareTrail().filter(::played).forEach { share ->
            val id = LINKS.first { it in share }.takeLast(LOGGED_ID_CHARS)
            assertTrue(
                "the share of $id was not answered from this device, so it asked YouTube. Lookups: $lookedUp",
                lookedUp.any { id in it && "(describe), skipped extraction" in it },
            )
        }
    }

    private fun unfinishedShares() = shareTrail().let { it.count(::done) < it.count(::played) }

    @Test
    fun aShareReopenedFromRecentsIsNotPlayedAgain() {
        instrumentation.startActivitySync(share(FIRST, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        val trail = shareTrailOnce { it.any(::ignored) }

        assertEquals("Recents replayed an old share and it played. Trail: $trail", 0, trail.count(::played))
        assertTrue("the replay was not recorded as ignored. Trail: $trail", trail.any(::ignored))
    }

    @Test
    fun aShareIsPlayedOnceThoughTheActivityIsRebuilt() {
        val activity = instrumentation.startActivitySync(share(FIRST))
        shareTrailOnce { it.any(::played) }
        instrumentation.runOnMainSync { activity.recreate() }
        val trail = shareTrailOnce { it.any(::ignored) }

        assertEquals("the share must play exactly once. Trail: $trail", 1, trail.count(::played))
        assertTrue("the rebuild was not recorded as a replay. Trail: $trail", trail.any(::ignored))
    }

    /** The other half: a replay guard that also swallowed real shares would pass both tests above. */
    @Test
    fun aNewShareIntoTheOpenActivityIsPlayed() {
        instrumentation.startActivitySync(share(FIRST))
        shareTrailOnce { it.any(::played) }
        instrumentation.targetContext.startActivity(
            share(SECOND, Intent.FLAG_ACTIVITY_SINGLE_TOP, clearTask = false),
        )
        val trail = shareTrailOnce { lines -> lines.count(::played) >= 2 }

        assertEquals("both shares must play. Trail: $trail", 2, trail.count(::played))
        assertTrue(
            "the second share did not arrive by onNewIntent. Trail: $trail",
            trail.any { "via=onNewIntent" in it },
        )
        assertTrue("a fresh share was taken for a replay. Trail: $trail", trail.none(::ignored))
    }

    /** The list id names nothing, and CI is signed out, so the page asks YouTube nothing. */
    @Test
    fun aSharedPlaylistOpensItsPageOnceAndPlaysNothing() {
        val activity = instrumentation.startActivitySync(share(PLAYLIST))
        shareTrailOnce { it.any(::openedAPage) }
        instrumentation.runOnMainSync { activity.recreate() }
        val trail = shareTrailOnce { it.any(::ignored) }

        assertEquals("the page must open exactly once. Trail: $trail", 1, trail.count(::openedAPage))
        assertTrue("the rebuild was not recorded as a replay. Trail: $trail", trail.any(::ignored))
        assertTrue("a list is not a video, so nothing plays. Trail: $trail", trail.none(::played))
    }

    private fun share(url: String, extraFlags: Int = 0, clearTask: Boolean = true) =
        Intent(instrumentation.targetContext, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "have a look $url")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or extraFlags)
            .addFlags(if (clearTask) Intent.FLAG_ACTIVITY_CLEAR_TASK else 0)

    private fun shareTrailOnce(done: (List<String>) -> Boolean): List<String> {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done(shareTrail()) && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        instrumentation.waitForIdleSync()
        return shareTrail()
    }

    private fun shareTrail() = Breadcrumbs.snapshot().filter { it.tag == "share" }.map { it.message }

    private fun played(line: String) = line.startsWith("shared link ->")

    private fun openedAPage(line: String) = "shared link opens the page of playlist VLPLnothing0001" in line

    private fun ignored(line: String) = line.startsWith("ignored a replayed share")

    private fun done(line: String) = line.startsWith(MainActivity.SHARE_DONE)

    private companion object {
        const val FIRST = "https://www.youtube.com/watch?v=noVideo0001"
        const val SECOND = "https://www.youtube.com/watch?v=noVideo0002"
        val LINKS = listOf(FIRST, SECOND)
        const val PLAYLIST = "https://www.youtube.com/playlist?list=PLnothing0001"
        const val LOGGED_ID_CHARS = 11
        const val TIMEOUT_MS = 10_000L
        const val SHARE_SETTLE_MS = 10_000L
        const val SHARE_JOIN_MS = 60_000L
        const val QUEUE_LINES_SHOWN = 20
        const val POLL_MS = 50L
    }
}
