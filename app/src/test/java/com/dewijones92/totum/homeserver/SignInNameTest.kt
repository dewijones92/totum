package com.dewijones92.totum.homeserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInNameTest {

    private val chosen = InMemoryChosenName()

    private fun nameOf(id: String, inAndroid: String = "Acme Tab 5", chosen: ChosenName = InMemoryChosenName()) =
        SignInName({ id }, { inAndroid }, chosen)

    @Test
    fun `two tablets of one model have two names, and one tablet always the same`() {
        val one = nameOf("a3f9c1d2-0000").forSigningIn()

        assertEquals("Acme Tab 5 (a3f9)", one)
        assertEquals(one, nameOf("a3f9c1d2-0000").forSigningIn())
        assertNotEquals(one, nameOf("77c1e0aa-0000").forSigningIn())
    }

    @Test
    fun `a typed name comes before Android's, and an empty one brings Android's back`() {
        val name = nameOf("a3f9c1d2", chosen = chosen)

        name.choose("  Kitchen tablet ")
        assertEquals("Kitchen tablet", name.plain())
        assertEquals("Kitchen tablet (a3f9)", name.forSigningIn())

        name.choose("   ")
        assertEquals("Acme Tab 5", name.plain())
    }

    @Test
    fun `leaving Android's name as it is does not freeze it`() {
        var inAndroid = "Acme Tab 5"
        val name = SignInName({ "a3f9" }, { inAndroid }, chosen)

        name.choose("Acme Tab 5")
        inAndroid = "Study tablet"

        assertEquals("Study tablet", name.plain())
    }

    @Test
    fun `the letters of the id survive the server's cut at 60`() {
        val long = nameOf("a3f9c1d2", inAndroid = "Tablet ".repeat(20)).forSigningIn()

        assertTrue(long, long.length <= 60)
        assertTrue(long, long.endsWith(" (a3f9)"))
    }
}
