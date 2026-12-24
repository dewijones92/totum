package com.dewijones92.totum.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignInPageTest {

    @Test
    fun `a space the keyboard left after the address is not part of the page opened`() {
        assertEquals("https://totumauth.example.org/?device=My%20phone", signInPage(" example.org ", "My%20phone"))
    }

    @Test
    fun `no address opens nothing`() {
        assertNull(signInPage("", "phone"))
        assertNull(signInPage("  ", "phone"))
    }
}
