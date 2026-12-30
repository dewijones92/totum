package com.dewijones92.totum.family

import com.dewijones92.totum.data.family.Adopted
import com.dewijones92.totum.data.family.nameOf
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.di.fake.FakeDeviceBook
import com.dewijones92.totum.di.fake.FakeSignedInDevices
import com.dewijones92.totum.homeserver.DeviceLabelStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyEndsTest {
    private var now = 1_000_000L
    private val signedIn = FakeSignedInDevices(
        listOf(SignedInDevice("s1", "Phone", isThisOne = true), SignedInDevice("s2", "Tablet")),
    )
    private val book = FakeDeviceBook { now }
    private val hidden = mutableListOf<String>()
    private val labels = DeviceLabelStore()
    private val devices = WatchedAdopted(hide = { hidden += it })
    private val controllers = WatchedAdopted()
    private val ends = FamilyEnds({ "phone" }, devices, controllers, signedIn, book, labels) { now }

    private suspend fun bothHaveTold() {
        book.tell(DeviceTold("s1", "phone", DeviceFacts()))
        book.tell(DeviceTold("s2", "tablet", DeviceFacts()))
        devices.keep(Adopted("tablet", "Tablet", "secret", "s2"))
    }

    @Test
    fun `one that is signed out elsewhere is let go of after an hour, and not at the first look`() = runTest {
        bothHaveTold()
        ends.look()
        signedIn.devices = signedIn.devices.take(1)

        now += HOUR_MS
        ends.look()
        assertEquals(1, devices.agreed.value.size)

        now += HOUR_MS
        ends.look()
        assertTrue(devices.agreed.value.isEmpty())
    }

    @Test
    fun `a home server that does not answer ends nothing, however often`() = runTest {
        bothHaveTold()
        signedIn.instead = HomeAnswer.No("down")
        repeat(5) {
            now += HOUR_MS
            ends.look()
        }
        assertEquals(1, devices.agreed.value.size)
    }

    @Test
    fun `a sign-out by a person ends it at once, and one that failed does not`() = runTest {
        bothHaveTold()
        val heard = HeardSignOuts(signedIn, ends::signedOut)

        signedIn.refusing["s2"] = HomeAnswer.No("no", 500)
        heard.signOut("s2")
        assertEquals(1, devices.agreed.value.size)

        signedIn.refusing.clear()
        heard.signOut("s2")
        assertTrue(devices.agreed.value.isEmpty())
    }

    @Test
    fun `when this device is signed out, both kinds of agreement are over`() = runTest {
        bothHaveTold()
        controllers.keep(Adopted("other", "Other", "secret"))
        ends.thisOneSignedOut()
        assertTrue(devices.agreed.value.isEmpty() && controllers.agreed.value.isEmpty())
    }

    @Test
    fun `it is called by the label it has now, also after a new sign-in, and its name is not logged`() = runTest {
        bothHaveTold()
        val name = { labels.labels.value.nameOf(devices.agreed.value.single()) }
        assertEquals("Tablet", name())
        val before = SignedInDevice("s2", "Tablet (k9x2)")
        labels.change { it.put(before, DeviceMark(label = "Kitchen")) }
        assertEquals("Kitchen", name())

        signedIn.devices = listOf(signedIn.devices.first(), before.copy(id = "s3"))
        book.tell(DeviceTold("s3", "tablet", DeviceFacts()))
        ends.look()
        assertEquals("s3", devices.agreed.value.single().signIn)
        assertEquals("Kitchen", name())

        labels.change { it.put(before.copy(id = "s3"), DeviceMark()) }
        assertEquals("Tablet", name())
        assertTrue("$hidden", "Tablet" in hidden)
    }

    private companion object {
        const val HOUR_MS = 3_600_000L
    }
}
