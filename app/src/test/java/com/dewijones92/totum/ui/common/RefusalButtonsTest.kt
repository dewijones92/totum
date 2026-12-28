package com.dewijones92.totum.ui.common

import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.targets.WayOut
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.MessagePlace
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.tell.readingTimeMs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefusalButtonsTest {

    private val lounge = PlayOnOption(Target("lounge", "Lounge TV", TargetKind.TV), power = TargetPower.ON)
    private val asleep = PlayOnOption(Target("bed", "Bedroom TV", TargetKind.TV), power = TargetPower.ASLEEP)

    @Test
    fun `FetchCopy is primary and Listen stays visible as secondary instead of shadowing it`() {
        val fetch = MessageButton("⬇️ Get a 1080p copy", 10_000L) {}
        val listen = MessageButton("🎧 Listen", 10_000L) {}

        val chosen = chooseRefusalButtons(WayOut.FetchCopy(1080), fetch, listen)

        assertEquals(fetch, chosen.primary)
        assertEquals(listen, chosen.secondary)
    }

    @Test
    fun `an awake TV is primary and Listen stays available as secondary`() {
        val cast = MessageButton("▶️ Play on Lounge TV", 10_000L) {}
        val listen = MessageButton("🎧 Listen", 10_000L) {}

        val chosen = chooseRefusalButtons(WayOut.PlayOn(lounge), cast, listen)

        assertEquals(cast, chosen.primary)
        assertEquals(listen, chosen.secondary)
    }

    @Test
    fun `a sleeping TV stays secondary behind Listen`() {
        val wake = MessageButton("▶️ Play on Bedroom TV", 10_000L) {}
        val listen = MessageButton("🎧 Listen", 10_000L) {}

        val chosen = chooseRefusalButtons(WayOut.PlayOn(asleep), wake, listen)

        assertEquals(listen, chosen.primary)
        assertEquals(wake, chosen.secondary)
    }

    @Test
    fun `single actions appear alone with no secondary button`() {
        val fetch = MessageButton("⬇️ Get a 1080p copy") {}
        val listen = MessageButton("🎧 Listen") {}

        assertEquals(RefusalActionChoice(fetch, null), chooseRefusalButtons(WayOut.FetchCopy(1080), fetch, null))
        assertEquals(RefusalActionChoice(listen, null), chooseRefusalButtons(null, null, listen))
        assertEquals(RefusalActionChoice(null, null), chooseRefusalButtons(null, null, null))
    }

    @Test
    fun `Teller fires secondaryButtonTapped once and honours its reading time`() = runTest {
        var now = 0L
        val teller = Teller(backgroundScope, toast = {}, nowMs = { now })
        val place = MessagePlace()
        teller.enter(place)
        teller.focus(place, true)

        var fetchTaps = 0
        var listenTaps = 0
        val message = Message.Failure(
            words = "VP9 at 3840x2160 is beyond this device, which reaches 1080p",
            tag = Teller.PLAY_TAG,
            button = MessageButton("⬇️ Get a 1080p copy", 8_000L) { fetchTaps++ },
            secondaryButton = MessageButton("🎧 Listen", 12_000L) { listenTaps++ },
        )

        assertEquals(12_000L, readingTimeMs(message))

        teller.tell(message)
        val shown = teller.showing.value!!
        teller.secondaryButtonTapped(shown)
        teller.secondaryButtonTapped(shown)

        assertEquals(0, fetchTaps)
        assertEquals(1, listenTaps)
        assertNull(teller.showing.value)
    }
}
