package com.dewijones92.totum.ui.common

import com.dewijones92.totum.theme.DarkColorScheme
import com.dewijones92.totum.theme.LightColorScheme
import com.dewijones92.totum.theme.contrast
import org.junit.Assert.assertTrue
import org.junit.Test

class AButtonOnAStripCanBeReadTest {

    @Test
    fun `the words of a button on a strip stand out from it, in the light and in the dark`() {
        mapOf("light" to LightColorScheme, "dark" to DarkColorScheme).forEach { (name, scheme) ->
            val seen = contrast(scheme.onAStrip().primary, scheme.secondaryContainer)

            assertTrue("$name: $seen", seen >= TEXT_NEEDS)
        }
    }

    private companion object {
        const val TEXT_NEEDS = 4.5f
    }
}
