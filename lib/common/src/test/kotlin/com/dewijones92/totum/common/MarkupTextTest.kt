package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkupTextTest {

    @Test
    fun `the five signs that XML minds are written as names, each once`() {
        assertEquals("a &lt;b&gt; &amp; &quot;c&quot; it&apos;s", MarkupText.escape("a <b> & \"c\" it's"))
        assertEquals("&amp;lt;", MarkupText.escape("&lt;"))
    }

    @Test
    fun `what was written comes back as it was`() {
        listOf("a <b> & \"c\" it's", "&lt; &amp; &#39;", "https://example.com/p?a=1&lt=2").forEach {
            assertEquals(it, MarkupText.plain(MarkupText.escape(it)))
        }
    }

    @Test
    fun `the names that subtitles use are read too, and signs for the direction of writing go`() {
        assertEquals("it's \"fine\" now", MarkupText.plain("&rlm;it&#39;s &quot;fine&quot;&nbsp;now&lrm;"))
        assertEquals("&lt;", MarkupText.plain("&amp;lt;"))
    }
}
