package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabsTest {
    private fun page(name: String) = PageAddress.read("https://$name.example/")

    private fun names(tabs: Tabs) = tabs.all.map { it.address?.site?.substringBefore('.') }

    private val three = Tabs()
        .opened(TabKind.ORDINARY, page("one"))
        .opened(TabKind.ORDINARY, page("two"))
        .opened(TabKind.ORDINARY, page("three"))

    @Test
    fun `a new tab is in front, and one opened behind stands beside the page it came from`() {
        assertEquals("three", three.current?.address?.host?.substringBefore('.'))
        val behind = three.chosen(three.all.first().id).opened(TabKind.ORDINARY, page("new"), inFront = false)
        assertEquals(listOf("one", "new", "two", "three"), names(behind))
        assertEquals(three.all.first().id, behind.chosen)
    }

    @Test
    fun `closing the tab in front shows the one beside it`() {
        val middle = three.chosen(three.all[1].id)
        assertEquals(three.all[2].id, middle.closed(three.all[1].id).chosen)
        assertEquals(three.all[1].id, three.closed(three.all[2].id).chosen)
        assertEquals(three.chosen, three.closed(three.all[0].id).chosen)
        assertNull(three.closedAll(TabKind.ORDINARY).chosen)
    }

    @Test
    fun `closing a window shows the tab it was opened from, and the one beside it when that is gone`() {
        val (one, two, last) = three.all.map(Tab::id)
        val window = three.chosen(one).opened(TabKind.ORDINARY, from = one)
        val inFront = checkNotNull(window.chosen)
        assertEquals(one, window.closed(inFront).chosen)
        assertEquals(last, window.closed(one).closed(inFront).chosen)
        assertEquals("another one is in front", two, window.chosen(two).closed(inFront).chosen)
    }

    @Test
    fun `a private window shows an ordinary tab again only when it was opened over that one`() {
        val mixed = Tabs().opened(TabKind.ORDINARY, page("one")).opened(TabKind.PRIVATE, page("secret"))
            .opened(TabKind.ORDINARY, page("two"))
        val (one, secret, _) = mixed.all.map(Tab::id)
        listOf(one, secret).forEach { front ->
            val window = mixed.chosen(front).opened(TabKind.PRIVATE, from = front)
            assertEquals(front, window.closed(checkNotNull(window.chosen)).chosen)
        }
        val alone = mixed.chosen(one).opened(TabKind.PRIVATE, from = one)
        assertEquals("its opener is gone", secret, alone.closed(one).closed(checkNotNull(alone.chosen)).chosen)
    }

    @Test
    fun `closing an ordinary tab does not bring a private one to the front while an ordinary one is there`() {
        val mixed = Tabs().opened(TabKind.ORDINARY, page("one")).opened(TabKind.PRIVATE, page("secret"))
            .opened(TabKind.ORDINARY, page("two"))
        assertEquals(mixed.all[0].id, mixed.closed(mixed.all[2].id).chosen)
    }

    @Test
    fun `a number is never used twice, and a tab never changes its kind`() {
        val closed = three.closed(three.all[2].id).opened(TabKind.PRIVATE)
        assertFalse(closed.all.last().id in three.all.map(Tab::id))
        val changed = closed.changed(closed.all.last().id) { it.copy(kind = TabKind.ORDINARY, title = "new") }
        assertEquals(TabKind.PRIVATE, changed.all.last().kind)
        assertEquals("new", changed.all.last().title)
    }

    @Test
    fun `there is a most, and nothing happens for a tab that is not there`() {
        val full = (1..Tabs.MOST + 5).fold(Tabs()) { tabs, _ -> tabs.opened(TabKind.ORDINARY) }
        assertTrue(full.isFull)
        assertEquals(Tabs.MOST, full.all.size)
        assertEquals(three, three.closed(TabId(99)))
        assertEquals(three, three.chosen(TabId(99)))
    }

    @Test
    fun `ordinary tabs come back, and nothing of a private one is written down`() {
        val mixed = three.opened(TabKind.PRIVATE, page("secret"), "My secret").opened(TabKind.ORDINARY)
            .chosen(three.all[1].id)
        val written = KeptTabs.write(mixed)
        assertFalse(written.contains("secret", ignoreCase = true))
        val back = KeptTabs.read(written)
        assertEquals(listOf("one", "two", "three"), names(back))
        assertEquals("two.example", back.current?.address?.host)
    }

    @Test
    fun `the tab that was in front comes back in front, also when another one has the same page`() {
        val twice = Tabs()
            .opened(TabKind.ORDINARY, page("one"), "first")
            .opened(TabKind.ORDINARY, page("one"), "second")
        twice.all.forEach { front ->
            assertEquals(front.title, KeptTabs.read(KeptTabs.write(twice.chosen(front.id))).current?.title)
        }
    }

    @Test
    fun `a damaged note is no tabs, and an address that is no page is left out`() {
        assertEquals(Tabs(), KeptTabs.read(null))
        assertEquals(Tabs(), KeptTabs.read("{oops"))
        assertEquals(0, KeptTabs.read("""[{"address":"file:///x"}]""").all.size)
    }

    @Test
    fun `a tab written into a log by mistake says nothing of its page`() {
        val said = three.toString() + three.all.first()
        assertFalse(said.contains("example"))
    }
}
