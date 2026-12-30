package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentOnTest {
    private val page = checkNotNull(PageAddress.read("https://one.example/"))
    private val other = checkNotNull(PageAddress.read("https://two.example/"))
    private val sent = SentOn()

    private fun goesAndBegins(address: PageAddress = page) {
        sent.goes(address)
        sent.begins(aPage = true)
    }

    @Test
    fun `a page that began and never came is asked for once more, and only once`() {
        goesAndBegins()
        assertEquals(page, sent.asksAgain(sent.sending))
        assertNull("the same loss", sent.asksAgain(sent.sending))
        assertTrue(sent.isAskedAgain(page))
        goesAndBegins()
        assertFalse(sent.mayBeLost)
        assertNull("the second time", sent.asksAgain(sent.sending))
    }

    @Test
    fun `before it began, once it came and after the person went elsewhere nothing is lost`() {
        sent.goes(page)
        sent.begins(aPage = false)
        assertFalse(sent.mayBeLost)
        sent.begins(aPage = true)
        assertTrue(sent.mayBeLost)
        sent.ends()
        assertNull(sent.asksAgain(sent.sending))
    }

    @Test
    fun `a page that goes to an empty one by itself is not lost`() {
        goesAndBegins()
        sent.begins(aPage = false)
        assertFalse(sent.mayBeLost)
    }

    @Test
    fun `asked again and then sent elsewhere, the page starts anew`() {
        goesAndBegins()
        sent.asksAgain(sent.sending)
        sent.goesElsewhere()
        assertFalse(sent.isAskedAgain(page))
        goesAndBegins()
        assertTrue(sent.mayBeLost)
    }

    @Test
    fun `a late look at an earlier sending does nothing, and another page may be lost anew`() {
        goesAndBegins()
        val earlier = sent.sending
        goesAndBegins(other)
        assertNull(sent.asksAgain(earlier))
        assertEquals(other, sent.asksAgain(sent.sending))
        goesAndBegins(page)
        assertEquals(page, sent.asksAgain(sent.sending))
        assertFalse(sent.toString().contains("example"))
    }
}
