package com.dewijones92.totum.ui

import androidx.compose.runtime.saveable.SaverScope
import com.dewijones92.totum.ui.search.SearchRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabNavigationTest {

    private val saverScope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private fun saved(nav: TabNavigation): List<Any?> = with(TabNavigation.Saver) { saverScope.save(nav) }!!

    @Test
    fun `a pending external search request survives being saved and restored`() {
        val nav = TabNavigation()
        nav.openSearch(SearchRequests.Request(7L, "grumbark"))

        val restored = TabNavigation.Saver.restore(saved(nav))!!

        assertTrue(restored.showSearch)
        assertEquals(7L, restored.pendingSearchRequest?.id)
        assertEquals("grumbark", restored.pendingSearchRequest?.query)
    }

    @Test
    fun `an applied request is no longer pending, so a restore does not run it again`() {
        val nav = TabNavigation()
        nav.openSearch(SearchRequests.Request(7L, "grumbark"))
        nav.searchRequestApplied()

        val restored = TabNavigation.Saver.restore(saved(nav))!!

        assertTrue(restored.showSearch)
        assertNull(restored.pendingSearchRequest)
    }

    @Test
    fun `opening ask drops a pending search request`() {
        val nav = TabNavigation()
        nav.openSearch(SearchRequests.Request(7L, "grumbark"))

        nav.openAsk("test")

        assertNull(nav.pendingSearchRequest)
    }
}
