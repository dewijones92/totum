package com.dewijones92.totum.cast

import com.dewijones92.totum.data.targets.PlayOn
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PlaysFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyRowTest {
    private val phone = PlayOnOption(PlayOn.phone)
    private val speaker = PlayOnOption(Target("speaker", "A speaker"))
    private val far = PlayOnOption(Target("tv-1", "A test TV", TargetKind.TV, fromAnywhere = true, soundOnly = true))
    private val tv = device("tv-1", DiscoveredProtocol.TOTUM_TV)
    private val renderer = device("tv-2", DiscoveredProtocol.DLNA)

    private fun device(id: String, protocol: DiscoveredProtocol) = DiscoveredDevice(
        id = "$protocol-$id",
        name = "A test TV",
        host = "192.0.2.7",
        port = 8766,
        protocol = protocol,
        deviceId = id,
    )

    private fun once(options: List<PlayOnOption>, devices: List<DiscoveredDevice>, last: PlaysFrom? = null) =
        eachDeviceOnce(options, devices) { last }

    @Test
    fun `a TV that both reach is one row with both ways, and is in no other list`() {
        val once = once(listOf(phone, speaker, far), listOf(tv, renderer))

        assertEquals(listOf(phone, speaker), once.fromHome)
        assertEquals(listOf(NearbyRow(tv, far), NearbyRow(renderer)), once.nearby)
        assertTrue(once.nearby.first().hasBothWays)
    }

    @Test
    fun `the first time there is nothing a tap does by itself, and then it is what was taken last`() {
        assertNull(once(listOf(far), listOf(tv)).nearby.single().onTap)
        PlaysFrom.entries.forEach { last ->
            assertEquals(last, once(listOf(far), listOf(tv), last).nearby.single().onTap)
        }
    }

    @Test
    fun `away from the TV only home is left, whatever was taken last`() {
        val row = once(listOf(far), listOf(tv.copy(remembered = true)), PlaysFrom.THIS_PHONE).nearby.single()

        assertEquals(PlaysFrom.HOME, row.onTap)
        assertFalse(row.hasBothWays)
    }

    @Test
    fun `a TV that is not let in plays from this phone, and one of another phone stays in the home list`() {
        assertEquals(PlaysFrom.THIS_PHONE, once(listOf(phone), listOf(tv), PlaysFrom.HOME).nearby.single().onTap)
        assertEquals(listOf(phone, far), once(listOf(phone, far), listOf(renderer)).fromHome)
    }
}
