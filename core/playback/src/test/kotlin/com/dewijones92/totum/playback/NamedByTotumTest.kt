package com.dewijones92.totum.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NamedByTotumTest {

    private var holds: MediaItem? = item("")
    private var itemCount = 1
    private var remote = true
    private var castDevice: String? = "LG TV"
    private var clock = 0L
    private val sent = CastLoadHold<MediaItem>({ clock })
    private val named = NamedByTotum(casting = { castDevice != null }, sentLast = { sent.unnamed() })

    private val player = stubPlayer { method, _ ->
        when (method) {
            "getCurrentMediaItem" -> holds
            "getMediaItemCount" -> itemCount
            "getDeviceInfo" -> DeviceInfo.Builder(
                if (remote) DeviceInfo.PLAYBACK_TYPE_REMOTE else DeviceInfo.PLAYBACK_TYPE_LOCAL,
            ).build()
            else -> Unanswered
        }
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    @Test
    fun `a TV that names nothing is playing what Totum sent it last, so its place can be saved`() {
        sent.asked("film", item("film"), startMs = 0)

        assertEquals("film", named.idOf(player))

        clock += 3 * 3_600_000L
        assertEquals("still, at the end of a long film", "film", named.idOf(player))
    }

    @Test
    fun `a TV that names its item is believed over what was sent`() {
        sent.asked("film", item("film"), startMs = 0)
        holds = item("another")

        assertEquals("another", named.idOf(player))
    }

    @Test
    fun `with two items on the TV and no name, no place is claimed for either`() {
        sent.asked("film", item("film"), startMs = 0)
        itemCount = 2
        assertNull(named.idOf(player))

        itemCount = 1
        assertEquals("one item again", "film", named.idOf(player))
    }

    @Test
    fun `the phone's own player, a finished cast and an empty player are never given the sent name`() {
        sent.asked("film", item("film"), startMs = 0)

        remote = false
        assertNull("the phone's own player", named.idOf(player))

        remote = true
        castDevice = null
        assertNull("nothing is being cast to", named.idOf(player))

        castDevice = "LG TV"
        holds = null
        assertNull("the player holds nothing", named.idOf(player))
    }

    @Test
    fun `nothing sent is no name`() {
        assertNull(named.idOf(player))
    }
}
