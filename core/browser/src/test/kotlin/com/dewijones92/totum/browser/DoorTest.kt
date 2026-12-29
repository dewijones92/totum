package com.dewijones92.totum.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoorTest {
    private fun why(kidLock: KidLockSays, askedFor: String?): WhyShut? =
        (Door.answer(kidLock, askedFor) as? DoorAnswer.Shut)?.why

    @Test
    fun `the kid lock shuts every way in`() {
        listOf(null, "https://news.example/", "file:///x").forEach {
            assertEquals(WhyShut.KID_LOCK, why(KidLockSays.LOCKED, it))
        }
    }

    @Test
    fun `when Totum is there and does not answer, the door stays shut`() {
        assertEquals(WhyShut.TOTUM_DOES_NOT_ANSWER, why(KidLockSays.NO_ANSWER, null))
    }

    @Test
    fun `without the lock it opens, with a page or without`() {
        listOf(KidLockSays.NOT_LOCKED, KidLockSays.NO_TOTUM).forEach {
            assertTrue(Door.answer(it, null) is DoorAnswer.Open)
            val open = Door.answer(it, "https://news.example/") as DoorAnswer.Open
            assertEquals("news.example", open.page?.host)
        }
    }

    @Test
    fun `another app opens a page on the internet and nothing else`() {
        assertEquals(WhyShut.HOME_NETWORK, why(KidLockSays.NOT_LOCKED, "http://192.168.1.1/restart"))
        listOf("file:///x", "about:config", "javascript:x", "intent://x", "").forEach {
            assertEquals(WhyShut.NOT_A_PAGE, why(KidLockSays.NOT_LOCKED, it))
        }
    }

    @Test
    fun `the page is found in a shared text`() {
        assertEquals("https://news.example/a", Door.pageIn("Look at this:\nhttps://news.example/a now"))
        assertNull(Door.pageIn("nothing here"))
        assertNull(Door.pageIn(null))
    }

    @Test
    fun `each answer is counted under its own name`() {
        assertEquals(Happened.DOOR_OPENED, DoorAnswer.Open(null).happened)
        assertEquals(Happened.DOOR_SHUT_KID_LOCK, DoorAnswer.Shut(WhyShut.KID_LOCK).happened)
        assertEquals(Happened.DOOR_SHUT_NO_ANSWER, DoorAnswer.Shut(WhyShut.TOTUM_DOES_NOT_ANSWER).happened)
        assertEquals(Happened.DOOR_SHUT_OTHER, DoorAnswer.Shut(WhyShut.HOME_NETWORK).happened)
    }
}
