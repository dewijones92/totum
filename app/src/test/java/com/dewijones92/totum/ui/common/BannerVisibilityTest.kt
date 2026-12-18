package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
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
    private val banners = BannerVisibility(clock = { nowMs }, log = { said += it }, formatTime = { "at-$it-ms" })

    private val title = "🏠 Home server"
    private fun piVersion(apart: Int) = HomeProblem(
        "pi-version",
        HomeSeverity.WARNING,
        "⚠️ The Pi runs 0.1.1130, the phone 0.1.${1130 + apart} ($apart apart)",
    )
    private fun disk(gb: Int) = HomeProblem("disk", HomeSeverity.WARNING, "⚠️ Only $gb GB free on the Pi")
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
        launch(start = CoroutineStart.UNDISPATCHED) { banners.watch(tag, content) }

    private fun TestScope.pass(ms: Long) {
        nowMs += ms
        advanceTimeBy(ms)
        runCurrent()
    }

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
        assertTrue(said.last().contains("[identity=home:pi-version=warning broken=false]"))
    }

    @Test
    fun `the same problem watched again with new words after it hid stays hidden`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        val again = watching("home", newerWarning)

        assertTrue("it returned at once: no second wait", again.isCompleted)
        assertTrue(banners.isHidden("home", newerWarning))
        assertTrue(said.last().contains("kept hidden: the same problem already hid"))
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
        assertTrue(said[2].contains("shown again: a different problem (was home:pi-version=warning broken=false)"))
        assertTrue(said[2].contains("[identity=home:disk=warning,pi-version=warning broken=false]"))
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
    fun `a home banner's identity is its problem keys and severities, not their words or order`() {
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
        assertNotEquals(
            homeProblemsBannerIdentity(listOf(piVersion(31))),
            homeProblemsBannerIdentity(listOf(piVersion(31).copy(severity = HomeSeverity.BROKEN))),
        )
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
        assertTrue("back to a warning: a different problem, shown again", banners.isUp("home", warning))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `one banner hiding leaves the others up`() = runTest {
        val polite = BannerContent(POLITE_SLOW_DOWN, "🐢 YouTube says slow down", listOf("until 12:00"))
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
        val slowDown = BannerContent(POLITE_SLOW_DOWN, "🐢 YouTube says slow down", listOf("until 12:00"))
        val bot = BannerContent(POLITE_BOT_SIGNED_IN, "🤖 YouTube asked if this is a bot", listOf("until 12:30"))
        watching("polite", slowDown)
        pass(WARNING_BANNER_VISIBLE_MS)

        watching("polite", bot)

        assertTrue(banners.isUp("polite", bot))
    }

    @Test
    fun `a banner with no content is not up`() {
        assertFalse(banners.isUp("home", null))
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
    fun `a timeout for a problem that has since changed hides nothing`() = runTest {
        val alsoDisk = home(piVersion(31), disk(9))
        watching("home", warning)
        watching("home", alsoDisk)

        banners.hideAfterTimeout("home", warning)

        assertTrue(banners.isUp("home", alsoDisk))
        assertFalse(banners.isHidden("home", warning))
    }

    @Test
    fun `every line names the banner, its identity, whether it is broken and why, and carries its words`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        assertTrue(
            said.all {
                it.startsWith("dewidebug banner home: ") &&
                    it.contains("[identity=home:pi-version=warning broken=false]")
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
        assertTrue(state, state.startsWith("hidden at at-5000-ms after 5 s, still up"))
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
