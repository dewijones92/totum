package com.dewijones92.totum.browser.app

import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Test

internal class ATabletGetsThePageOfAComputerTest : BrowserTest(withUBlock = true) {
    override fun answer(path: String): MockResponse = FakeWeb.page("news", "<h1>Made-up news</h1>")

    @Test
    fun aSiteHearsThatAPhoneIsAPhoneAndATabletIsNot() {
        open(news.at("/"))
        titleIs("news")
        val saysPhone = news.asked.first { it.target == "/" }.headers["User-Agent"].orEmpty().contains("Mobile")
        assertEquals(app.resources.configuration.smallestScreenWidthDp < SMALLEST_TABLET_DP, saysPhone)
    }

    private companion object {
        const val SMALLEST_TABLET_DP = 600
    }
}
