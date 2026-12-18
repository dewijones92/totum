package com.dewijones92.totum.ui.common

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BannerVisibilityTest {

    private val said = mutableListOf<String>()
    private val banners = BannerVisibility(clock = { 0L }, log = { said += it })

    private val title = "🏠 Home server"
    private val warning = BannerContent(title, listOf("⚠️ The Pi runs 0.1.1130, the phone 0.1.1161 (31 apart)"))
    private val newerWarning = BannerContent(title, listOf("⚠️ The Pi runs 0.1.1130, the phone 0.1.1162 (32 apart)"))
    private val broken = BannerContent(title, listOf("❌ The Pi is not answering"), broken = true)

    private fun TestScope.watching(tag: String, content: BannerContent?): Job =
        launch(start = CoroutineStart.UNDISPATCHED) { banners.watch(tag, content) }

    private fun TestScope.pass(ms: Long) {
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
    fun `a changed message is shown again for its own five seconds`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))

        watching("home", newerWarning)

        assertTrue("the new message is up", banners.isUp("home", newerWarning))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", newerWarning))
        assertEquals(4, said.size)
        assertTrue(said[0].contains("shown: a warning"))
        assertTrue(said[1].contains("hidden after 5 s"))
        assertTrue(said[2].contains("shown again: message changed"))
        assertTrue(said[3].contains("hidden after 5 s"))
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
        val sameWordsNowBroken = warning.copy(broken = true)
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))

        watching("home", sameWordsNowBroken)
        pass(10 * WARNING_BANNER_VISIBLE_MS)
        assertTrue("same words, now broken: up for as long as it is broken", banners.isUp("home", sameWordsNowBroken))

        watching("home", warning)
        assertTrue("back to a warning: a new message, shown again", banners.isUp("home", warning))
        pass(WARNING_BANNER_VISIBLE_MS)
        assertTrue(banners.isHidden("home", warning))
    }

    @Test
    fun `one banner hiding leaves the others up`() = runTest {
        val polite = BannerContent("🐢 YouTube says slow down", listOf("until 12:00"))
        val room = BannerContent("⚠️ Automatic downloads paused", listOf("They start again by themselves"))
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
    fun `a timeout for a message that has since changed hides nothing`() = runTest {
        watching("home", warning)
        watching("home", newerWarning)

        banners.hideAfterTimeout("home", warning)

        assertTrue(banners.isUp("home", newerWarning))
        assertFalse(banners.isHidden("home", warning))
    }

    @Test
    fun `every line names the banner, says whether it is broken and why, and carries its words`() = runTest {
        watching("home", warning)
        pass(WARNING_BANNER_VISIBLE_MS)

        assertTrue(said.all { it.startsWith("dewidebug banner home: ") && it.contains("[broken=false]") })
        assertTrue(said.first().contains("shown: a warning, it hides after 5 s"))
        assertTrue(said.last().contains("hidden after 5 s"))
        assertTrue(said.last().contains(warning.title))
        assertTrue(said.last().contains(warning.lines.single()))
    }
}
