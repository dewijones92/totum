package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Plays
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiversTest {

    private val found = DiscoveredDevice("id", "Living room", "192.0.2.7", 8000, DiscoveredProtocol.DLNA)

    @Test
    fun `a model Totum has measured is known, any other is a guess and is called one`() {
        val measured = found.receiver("webOS TV").plays as Plays.KnownForTheModel
        assertEquals("webOS TV", measured.model)
        assertTrue(measured.shapes.toString(), Shape("AVC", height = 1080) in measured.shapes)
        assertTrue(measured.shapes.toString(), Shape("HEVC", height = 2160) in measured.shapes)

        assertTrue(found.receiver().plays is Plays.Guessed)
    }

    @Test
    fun `what a screen said it plays is told as said by it`() {
        val screen = CastScreen("a PC", setOf(VideoCodecFamily.VP9), 1440, known = false)

        val said = Plays.SaidByIt(listOf(Shape("VP9", height = 1440)))
        assertEquals(said, screen.plays(saidByIt = true))
        assertEquals("before anything known of its model", said, found.receiver("webOS TV", screen).plays)
    }

    @Test
    fun `the way and the name are the ones that were chosen`() {
        val ways = DiscoveredProtocol.entries.associateWith { found.copy(protocol = it).receiver().way }

        assertEquals(
            mapOf(
                DiscoveredProtocol.CHROMECAST to SendWay.CHROMECAST,
                DiscoveredProtocol.DLNA to SendWay.DLNA,
                DiscoveredProtocol.AIRPLAY to SendWay.AIRPLAY,
                DiscoveredProtocol.TOTUM_TV to SendWay.TOTUM_TV,
            ),
            ways,
        )
        assertEquals("Living room", found.receiver().name)
    }
}
