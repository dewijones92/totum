package com.dewijones92.totum.ui.common

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BannerVisibilityTest {

    private val said = mutableListOf<String>()
    private var nowMs = 0L
    private var wallJumpMs = 0L
    private val banners = BannerVisibility(
        wallClock = { nowMs + wallJumpMs },
        elapsedClock = { nowMs },
        log = { said += it },
        formatTime = { "at-$it-ms" },
    )
    private val cover = MutableStateFlow(BannerCover.NONE)

    private class TestApp : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val title = "🏠 Home server"
    private fun piVersion(apart: Int) = HomeProblem(
        "pi-version",
        HomeSeverity.WARNING,
        "⚠️ The Pi runs 0.1.1130, the phone 0.1.${1130 + apart} ($apart apart)",
    )
    private fun disk(gb: Int) = HomeProblem("disk", HomeSeverity.WARNING, "⚠️ Only $gb GB free on the Pi")
    private val stalled = HomeProblem("stalled-download", HomeSeverity.WARNING, "⚠️ A download on the Pi is stuck")
    private fun home(vararg problems: HomeProblem) = BannerContent(
        homeProblemsBannerIdentity(problems.toList()),
        title,
        problems.map { it.text },
        broken = problems.any { it.severity == HomeSeverity.BROKEN },
    )

    private val warning = home(piVersion(31))
    private val newerWarning = home(piVersion(32))
    private val broken = home(HomeProblem("pi", HomeSeverity.BROKEN, "❌ The Pi is not answering"))

    private fun TestScope.watching(tag: String, content: BannerContent?): Job =
        launch(start = CoroutineStart.UNDISPATCHED) { banners.watch(tag, content, cover) }

    private fun TestScope.pass(ms: Long) {
        nowMs += ms
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun TestScope.covered(now: BannerCover) {
        cover.value = now
        runCurrent()
    }

    private fun counter(name: String): Long = Vitals.snapshot()[name]?.toLong() ?: 0L

    @Test
    fun `a warning is up for five seconds and then hidden, not a moment sooner`() = runTest {
        watching("home", warning)

        assertTrue(banners.isUp("home", warning))
        pass(WARNING_BANNER_VISIBLE_MS - 1)
        assertTrue("still up 1 ms before the five seconds", banners.isUp("home", warning))
        pass(1)
        assertFalse(banners.isUp("home", warning))
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `a broken banner is never hidden`() = runTest {
        watching("home", broken)

        pass(10 * WARNING_BANNER_VISIBLE_MS)

        assertTrue(banners.isUp("home", broken))
        assertFalse(banners.isHidden("home", broken))
        assertTrue(said.single().contains("kept: broken"))
    }

    @Test
    fun `a warning that appears while covered is not yet seen, and its five seconds start when it is on screen`() =
        runTest {
            covered(BannerCover.SHELL)
            watching("cover-first", warning)

            assertTrue(said.last().contains("shown: a warning"))
            assertTrue(said.last().contains("covered=player-or-page"))
            assertTrue(Vitals.snapshot().getValue("banner.cover-first").contains("not yet seen"))
            pass(10 * WARNING_BANNER_VISIBLE_MS)
            assertTrue("covered for 50 s: never seen, so still up", banners.isUp("cover-first", warning))

            covered(BannerCover.NONE)
            assertTrue(said.last().contains("first on screen: its 5 s start now"))
            pass(WARNING_BANNER_VISIBLE_MS - 1)
            assertTrue(banners.isUp("cover-first", warning))
            pass(1)
            assertTrue(banners.isHidden("cover-first", warning))
            assertTrue(said.last().contains("hidden after 5 s on screen"))
            assertTrue(said.last().contains("covered=no"))
        }

    @Test
    fun `covering it pauses the countdown and uncovering resumes it with what was left`() = runTest {
        watching("home", warning)
        pass(2_000)

        covered(BannerCover.SHELL)
        assertTrue(said.last().contains("countdown paused: covered, 3000 ms of its 5 s left"))
        assertTrue(said.last().contains("covered=player-or-page"))
        pass(10 * WARNING_BANNER_VISIBLE_MS)
        assertTrue("paused while covered", banners.isUp("home", warning))

        covered(BannerCover.NONE)
        assertTrue(said.last().contains("countdown resumes: on screen again, 3000 ms of its 5 s left"))
        pass(2_999)
        assertTrue(banners.isUp("home", warning))
        pass(1)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `the app going to the background pauses the countdown too`() = runTest {
        watching("home", warning)
        pass(1_000)

        covered(BannerCover.BACKGROUND)
        pass(10 * WARNING_BANNER_VISIBLE_MS)

        assertTrue(said.last().contains("covered=app-in-background"))
        assertTrue(banners.isUp("home", warning))
        covered(BannerCover.NONE)
        pass(4_000)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `a problem that ends in the background mid-countdown is still recorded as ended on return`() = runTest {
        watching("ended-away", warning)
        pass(2_000)
        covered(BannerCover.BACKGROUND)
        banners.gone("ended-away")

        covered(BannerCover.NONE)
        pass(WARNING_BANNER_VISIBLE_MS)

        val state = Vitals.snapshot().getValue("banner.ended-away")
        assertTrue(state, state.startsWith("not up, ended at"))
        assertTrue(said.last(), said.last().contains("gone: its problem ended while it showed"))
    }

    @Test
    fun `a problem that ends before its banner was ever on screen says so`() = runTest {
        cover.value = BannerCover.SHELL
        val watch = watching("never-seen", warning)

        banners.gone("never-seen")
        watch.cancel()

        val state = Vitals.snapshot().getValue("banner.never-seen")
        assertTrue(state, state.contains("its problem ended before it was ever on screen"))
    }

    @Test
    fun `the app stopping says background with no recomposition, pausing the countdown until it starts`() = runTest {
        val app = TestApp().apply { registry.currentState = Lifecycle.State.RESUMED }
        val stop = cover.followLifecycle(app.lifecycle) { false }
        assertEquals(BannerCover.NONE, cover.value)
        watching("lifecycle", warning)
        pass(1_000)

        app.registry.currentState = Lifecycle.State.CREATED
        runCurrent()
        assertEquals("ON_STOP alone, nothing composed, says background", BannerCover.BACKGROUND, cover.value)
        assertTrue(said.last().contains("countdown paused: covered, 4000 ms of its 5 s left"))
        assertTrue(said.last().contains("covered=app-in-background"))
        pass(10 * WARNING_BANNER_VISIBLE_MS)
        assertTrue("50 s in the background: still up", banners.isUp("lifecycle", warning))

        app.registry.currentState = Lifecycle.State.STARTED
        runCurrent()
        assertEquals(BannerCover.NONE, cover.value)
        assertTrue(said.last().contains("countdown resumes: on screen again, 4000 ms of its 5 s left"))
        pass(3_999)
        assertTrue(banners.isUp("lifecycle", warning))
        pass(1)
        assertTrue(banners.isHidden("lifecycle", warning))
        stop()
    }

    @Test
    fun `a player or page over the shell outranks the background, and a stopped follower writes nothing`() {
        val app = TestApp()
        var shell = true
        val stop = cover.followLifecycle(app.lifecycle) { shell }

        app.registry.currentState = Lifecycle.State.RESUMED
        assertEquals(BannerCover.SHELL, cover.value)
        app.registry.currentState = Lifecycle.State.CREATED
        assertEquals("covered by the player and in the background", BannerCover.SHELL, cover.value)

        shell = false
        stop()
        app.registry.currentState = Lifecycle.State.RESUMED
        assertEquals("no longer following: the lifecycle writes nothing", BannerCover.SHELL, cover.value)
        assertEquals(BannerCover.BACKGROUND, bannerCoverOf(shellCovered = false, Lifecycle.State.CREATED))
        assertEquals(BannerCover.NONE, bannerCoverOf(shellCovered = false, Lifecycle.State.STARTED))
    }

    @Test
    fun `the wall clock jumping forward does not eat into the five seconds on screen`() = runTest {
        watching("home", warning)
        pass(1_000)

        wallJumpMs = 60 * 60 * 1_000L
        covered(BannerCover.SHELL)

        assertTrue(said.last().contains("countdown paused: covered, 4000 ms of its 5 s left"))
        assertTrue("an hour's jump on the wall clock hid nothing", banners.isUp("home", warning))
        covered(BannerCover.NONE)
        pass(3_999)
        assertTrue(banners.isUp("home", warning))
        pass(1)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `a rewording before it was first on screen keeps it not yet seen, with its cover`() = runTest {
        covered(BannerCover.SHELL)
        watching("cover-reword", warning)

        banners.reworded("cover-reword", newerWarning)

        val state = Vitals.snapshot().getValue("banner.cover-reword")
        assertTrue(state, state.startsWith("shown but covered: not yet seen, reworded at"))
        assertTrue(state, state.contains("covered=player-or-page"))
        assertTrue(said.last().contains("same problem, new wording while covered (rewording 1): not yet seen"))
        assertTrue(said.last().contains("covered=player-or-page"))
        pass(10 * WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isUp("cover-reword", newerWarning))
        covered(BannerCover.NONE)
        assertTrue(said.last().contains("first on screen: its 5 s start now"))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("cover-reword", newerWarning))
    }

    @Test
    fun `a rewording while its countdown is paused keeps the pause, with its cover`() = runTest {
        watching("pause-reword", warning)
        pass(2_000)
        covered(BannerCover.BACKGROUND)

        banners.reworded("pause-reword", newerWarning)

        val state = Vitals.snapshot().getValue("banner.pause-reword")
        assertTrue(state, state.startsWith("shown but covered, reworded at"))
        assertTrue(state, state.contains("covered=app-in-background"))
        covered(BannerCover.NONE)
        assertTrue(said.last().contains("countdown resumes: on screen again, 3000 ms of its 5 s left"))
    }

    @Test
    fun `a problem that ends during picture-in-picture is gone, so its return shows again`() = runTest {
        watching("pip-end", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("pip-end", warning))

        banners.gone("pip-end", inPictureInPicture = true)

        assertTrue(said.last().contains("gone: its problem ended during picture-in-picture, after it had hidden"))
        assertEquals(1, banners.ends["pip-end"])
        banners.gone("pip-end")
        assertEquals("an end already recorded is not counted again", 1, banners.ends["pip-end"])
        watching("pip-end", warning)
        assertTrue(banners.isUp("pip-end", warning))
        assertTrue(said.last().contains("shown: a warning"))
    }

    @Test
    fun `the same message watched again after it hid stays hidden and starts no timer`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        val again = watching("home", warning)

        assertTrue("it returned at once: no second wait", again.isCompleted)
        assertTrue(banners.isHidden("home", warning))
        assertTrue(said.last().contains("kept hidden"))
    }

    @Test
    fun `a number changing inside the same problem after it hid keeps it hidden, and says so`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        banners.reworded("home", newerWarning)

        assertTrue("31 apart became 32 apart: the same problem, still hidden", banners.isHidden("home", newerWarning))
        assertFalse(banners.isUp("home", newerWarning))
        assertTrue(said.last().contains("kept hidden: same problem, new wording (rewording 1 since it showed)"))
        assertTrue("the line carries the new words", said.last().contains(newerWarning.lines.single()))
        assertTrue(said.last().contains("[problems=pi-version broken=false]"))
    }

    @Test
    fun `the same problem watched again with new words after it hid stays hidden`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        val again = watching("home", newerWarning)

        assertTrue("it returned at once: no second wait", again.isCompleted)
        assertTrue(banners.isHidden("home", newerWarning))
        assertTrue(said.last().contains("kept hidden: the same problems already hid"))
    }

    @Test
    fun `a problem going away after it hid keeps it hidden, and so does that problem coming back`() = runTest {
        val withStalled = home(piVersion(31), stalled)
        watching("home", withStalled)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", withStalled))

        val stalledFinished = watching("home", warning)

        assertTrue("it returned at once: no second wait", stalledFinished.isCompleted)
        assertTrue("the stalled download finished: the Pi line stays hidden", banners.isHidden("home", warning))
        assertTrue(
            said.last().contains("kept hidden: no new problem (the set that hid was pi-version+stalled-download)"),
        )

        watching("home", withStalled)
        assertTrue("stalled again: it was in the set that hid", banners.isHidden("home", withStalled))

        val alsoDisk = home(piVersion(31), disk(9))
        watching("home", alsoDisk)
        assertTrue("a disk problem was not in the set that hid: shown", banners.isUp("home", alsoDisk))
    }

    @Test
    fun `a problem going away while it showed leaves it up and starts its five seconds again`() = runTest {
        val withStalled = home(piVersion(31), stalled)
        watching("home", withStalled)
        pass(3_000)

        watching("home", warning)

        assertTrue(banners.isUp("home", warning))
        assertTrue(said.last().contains("a problem went away while it showed (was pi-version+stalled-download)"))
        pass(WARNING_BANNER_VISIBLE_MS - 1)
        assertTrue(banners.isUp("home", warning))
        pass(1)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `a rewording while up updates the words but keeps the five seconds from when it appeared`() = runTest {
        watching("home", warning)
        pass(3_000)

        banners.reworded("home", newerWarning)
        assertTrue(banners.isUp("home", newerWarning))
        assertTrue(said.last().contains("same problem, new wording while up (rewording 1)"))
        pass(WARNING_BANNER_VISIBLE_MS - 3_000)

        assertTrue(
            "hidden 5 s after it first appeared, not 5 s after the rewording",
            banners.isHidden("home", newerWarning),
        )
        assertTrue("the hide names the latest words", said.last().contains(newerWarning.lines.single()))
    }

    @Test
    fun `a new problem key is a different problem and shows again for its own five seconds`() = runTest {
        val alsoDisk = home(piVersion(31), disk(9))
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))

        watching("home", alsoDisk)

        assertTrue("a disk problem joined: shown again", banners.isUp("home", alsoDisk))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", alsoDisk))
        assertEquals(4, said.size)
        assertTrue(said[0].contains("shown: a warning"))
        assertTrue(said[1].contains("hidden after 5 s"))
        assertTrue(said[2].contains("shown again: a new problem (was pi-version broken=false)"))
        assertTrue(said[2].contains("[problems=disk+pi-version broken=false covered=no]"))
        assertTrue(said[3].contains("hidden after 5 s"))
    }

    @Test
    fun `a rewording reported for a different problem changes nothing`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        val before = said.size

        banners.reworded("home", home(disk(9)))

        assertEquals("a new problem comes through watch, not as a rewording", before, said.size)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `a home banner's identity is its problem keys, not their words or order, and red is its broken flag`() {
        assertEquals(
            homeProblemsBannerIdentity(listOf(piVersion(31))),
            homeProblemsBannerIdentity(listOf(piVersion(32))),
        )
        assertEquals(
            homeProblemsBannerIdentity(listOf(disk(9), piVersion(31))),
            homeProblemsBannerIdentity(listOf(piVersion(31), disk(8))),
        )
        assertNotEquals(
            homeProblemsBannerIdentity(listOf(piVersion(31))),
            homeProblemsBannerIdentity(listOf(piVersion(31), disk(9))),
        )
        assertTrue(home(piVersion(31).copy(severity = HomeSeverity.BROKEN)).broken)
        assertFalse(home(piVersion(31)).broken)
    }

    @Test
    fun `a banner that goes away and comes back with the same text is shown again`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))

        watching("home", null)
        assertFalse("nothing is hidden for a banner that is gone", banners.isHidden("home", warning))
        watching("home", warning)

        assertTrue(banners.isUp("home", warning))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `turning broken always shows and stays, and turning back to a warning shows it again`() = runTest {
        val sameWordsNowBroken = home(piVersion(31).copy(severity = HomeSeverity.BROKEN))
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))

        watching("home", sameWordsNowBroken)
        pass(10 * WARNING_BANNER_VISIBLE_MS)
        assertTrue("same words, now broken: up for as long as it is broken", banners.isUp("home", sameWordsNowBroken))

        watching("home", warning)
        assertTrue("back to a warning: shown again", banners.isUp("home", warning))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `one banner hiding leaves the others up`() = runTest {
        val polite = BannerContent(
            politeIdentity(PoliteProblem.SLOW_DOWN, 1L),
            "🐢 YouTube says slow down",
            listOf("until 12:00"),
        )
        val room = BannerContent(DOWNLOAD_ROOM_PAUSED, "⚠️ Automatic downloads paused", listOf("They start again"))
        watching("polite", polite)
        pass(3_000)
        watching("room", room)

        pass(2_000)

        assertTrue(banners.isHidden("polite", polite))
        assertTrue("the room banner started later and is still up", banners.isUp("room", room))
        pass(3_000)
        assertTrue(banners.isHidden("room", room))
    }

    @Test
    fun `a polite banner that changes kind shows again`() = runTest {
        val slowDown = BannerContent(
            politeIdentity(PoliteProblem.SLOW_DOWN, 1L),
            "🐢 YouTube says slow down",
            listOf("until 12:00"),
        )
        val bot = BannerContent(
            politeIdentity(PoliteProblem.BOT_SIGNED_IN, 1L),
            "🤖 YouTube asked if this is a bot",
            listOf("until 12:30"),
        )
        watching("polite", slowDown)
        pass(WARNING_BANNER_VISIBLE_MS)

        watching("polite", bot)

        assertTrue(banners.isUp("polite", bot))
    }

    @Test
    fun `a polite problem of a new generation shows again and the same generation stays hidden`() = runTest {
        fun slowDown(generation: Long, until: String) = BannerContent(
            politeIdentity(PoliteProblem.SLOW_DOWN, generation),
            "🐢 YouTube says slow down",
            listOf("until $until"),
        )
        watching("polite", slowDown(1L, "12:00"))
        pass(WARNING_BANNER_VISIBLE_MS)

        watching("polite", slowDown(1L, "12:05"))
        assertTrue("renewed before its end: the same problem", banners.isHidden("polite", slowDown(1L, "12:05")))

        watching("polite", slowDown(2L, "12:10"))
        assertTrue("renewed after its end: a new problem", banners.isUp("polite", slowDown(2L, "12:10")))
    }

    @Test
    fun `a hidden banner holds the top for the status-bar padding until its exit has finished`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        assertFalse(banners.isUp("home", warning))
        assertTrue("its exit is still running", banners.holdsTheTop("home", warning))
        banners.exitFinished("home")
        assertFalse(banners.holdsTheTop("home", warning))
    }

    @Test
    fun `a banner with no content is not up`() {
        assertFalse(banners.isUp("home", null))
        assertFalse(banners.holdsTheTop("home", null))
    }

    @Test
    fun `a watch cancelled before its five seconds hides nothing and the next one starts five seconds again`() =
        runTest {
            val first = watching("home", warning)
            pass(3_000)
            first.cancel()
            pass(WARNING_BANNER_VISIBLE_MS)
            assertTrue("a cancelled timer hid nothing", banners.isUp("home", warning))

            watching("home", warning)
            pass(WARNING_BANNER_VISIBLE_MS - 1)
            assertTrue(banners.isUp("home", warning))
            pass(1)
            assertTrue(banners.isHidden("home", warning))
            assertTrue(said.any { it.contains("the banners left the screen before it hid") })
        }

    @Test
    fun `the shell coming back before it hid counts as restarted, not as a second warning shown`() = runTest {
        val shownBefore = counter("banner.warningsShown")
        val restartedBefore = counter("banner.warningsRestarted")
        val first = watching("restart-count", warning)
        pass(3_000)
        first.cancel()

        watching("restart-count", warning)

        assertEquals(shownBefore + 1, counter("banner.warningsShown"))
        assertEquals(restartedBefore + 1, counter("banner.warningsRestarted"))
    }

    @Test
    fun `a timeout for a problem that has since changed hides nothing`() = runTest {
        val alsoDisk = home(piVersion(31), disk(9))
        watching("home", warning)
        watching("home", alsoDisk)

        banners.hideAfterTimeout("home", warning)

        assertTrue(banners.isUp("home", alsoDisk))
        assertFalse(banners.isHidden("home", warning))
    }

    @Test
    fun `every line names the banner, its problems, whether it is broken and why, and carries its words`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        assertTrue(
            said.all {
                it.startsWith("dewidebug banner home: ") && it.contains("[problems=pi-version broken=false")
            },
        )
        assertTrue(said.first().contains("shown: a warning, it hides after 5 s"))
        assertTrue(said.last().contains("hidden after 5 s"))
        assertTrue(said.last().contains(warning.title))
        assertTrue(said.last().contains(warning.lines.single()))
    }

    @Test
    fun `the state in the report's vitals carries the time from the injected log-time formatter`() = runTest {
        watching("clock-check", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        val state = Vitals.snapshot().getValue("banner.clock-check")
        assertTrue(state, state.startsWith("hidden at at-5000-ms after 5 s on screen, still up"))
    }

    @Test
    fun `many rewordings are counted, and logged on the first and every twentieth`() = runTest {
        watching("count-check", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        val before = said.size

        (1..40).forEach { banners.reworded("count-check", home(piVersion(31 + it))) }

        val reworded = said.drop(before)
        assertEquals(3, reworded.size)
        assertTrue(reworded[0].contains("rewording 1 "))
        assertTrue(reworded[1].contains("rewording 20 "))
        assertTrue(reworded[2].contains("rewording 40 "))
        assertTrue(
            "the state stays current between logged lines",
            Vitals.snapshot().getValue("banner.count-check").contains("hidden: reworded at"),
        )
    }
}
