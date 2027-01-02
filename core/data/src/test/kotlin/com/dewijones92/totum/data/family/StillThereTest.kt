package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.home.DeviceBook
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.SignedInDevice
import org.junit.Assert.assertEquals
import org.junit.Test

class StillThereTest {
    private val tablet = Adopted("own-tablet", "Tablet", "secret", signIn = "s-tablet")
    private val hour = 3_600_000L

    private fun signedIn(vararg ids: String) =
        HomeAnswer.Ok(ids.map { SignedInDevice(it, "A device", isThisOne = it == "s-phone") })

    private fun book(vararg told: Pair<String, String>) = HomeAnswer.Ok(
        told.fold(DeviceBook()) { book, (signIn, own) -> book.hear(DeviceTold(signIn, own, DeviceFacts()), nowMs = 1) },
    )

    private val phone = "s-phone" to "own-phone"
    private val nobody = HomeAnswer.No("❌ The home server didn't answer", unreachable = true)

    private fun Adopted.asked(
        list: HomeAnswer<List<SignedInDevice>>,
        book: HomeAnswer<DeviceBook>,
        nowMs: Long = 10 * hour,
    ) = stillThere("own-phone", list, book, nowMs)

    @Test
    fun `a device that signs in again, as it does for a new name, is the same device`() {
        val renamed = book(phone, "s-tablet" to "own-tablet", "s-new" to "own-tablet")

        val still = tablet.asked(signedIn("s-phone", "s-new"), renamed)

        assertEquals(StillThere.Yes(tablet.copy(signIn = "s-new")), still)
    }

    @Test
    fun `lists that could not be read, or that do not hold this phone, say nothing`() {
        val whole = book(phone)

        assertEquals(StillThere.NotKnown, tablet.asked(nobody, whole))
        assertEquals(StillThere.NotKnown, tablet.asked(signedIn("s-phone"), nobody))
        assertEquals("an empty list", StillThere.NotKnown, tablet.asked(signedIn(), whole))
        assertEquals("a list of others", StillThere.NotKnown, tablet.asked(signedIn("s-other"), whole))
        assertEquals("a server that lost its book", StillThere.NotKnown, tablet.asked(signedIn("s-phone"), book()))
    }

    @Test
    fun `it is gone when two looks an hour apart both miss it, and not before`() {
        val without = signedIn("s-phone")
        val first = tablet.asked(without, book(phone)) as StillThere.Yes
        assertEquals(10 * hour, first.adopted.missingSinceMs)

        assertEquals(StillThere.Yes(first.adopted), first.adopted.asked(without, book(phone), 11 * hour - 1))
        assertEquals(StillThere.Gone, first.adopted.asked(without, book(phone), 11 * hour))
    }

    @Test
    fun `one that is seen in between starts the hour again`() {
        val missed = tablet.copy(missingSinceMs = 10 * hour)

        val seen = missed.asked(signedIn("s-phone", "s-tablet"), book(phone), 20 * hour)

        assertEquals(StillThere.Yes(tablet), seen)
    }
}
