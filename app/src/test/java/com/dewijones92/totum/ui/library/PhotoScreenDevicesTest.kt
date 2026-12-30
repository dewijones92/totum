package com.dewijones92.totum.ui.library

import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.playback.ScreenTarget
import com.dewijones92.totum.playback.ScreenTargets
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoScreenDevicesTest {

    private fun option(id: String, kind: TargetKind) = PlayOnOption(Target(id, "label-$id", kind))

    @Test
    fun `the photo viewer lists the Pi's screens beside the phone's own, and nothing that shows no photo`() {
        val own = ScreenTargets(present = listOf(ScreenTarget("fire1", "Silk")))
        val offered = listOf(
            option("phone", TargetKind.PHONE),
            option("bar", TargetKind.SPEAKER),
            option("lg-tv", TargetKind.TV),
            option("cast", TargetKind.CHROMECAST),
            option("browser-1", TargetKind.BROWSER),
            option("tablet", TargetKind.OWN_DEVICE),
        )

        val shown = screensWithDevices(own, offered)

        assertEquals(
            listOf("fire1", "lg-tv", "cast", "browser-1"),
            shown.present.map { it.id },
        )
        assertEquals("label-lg-tv", shown.present.first { it.id == "lg-tv" }.name)
    }

    @Test
    fun `with no Pi devices the viewer lists only the phone's own screens`() {
        val own = ScreenTargets(present = listOf(ScreenTarget("fire1", "Silk")), pageUrl = "http://phone/screen")

        assertEquals(own, screensWithDevices(own, emptyList()))
    }

    @Test
    fun `the nearby TV that is connected takes photos too, and is listed once`() {
        val own = ScreenTargets(nearby = ScreenTarget("dlna-1", "label-lg-tv"))

        val offered = listOf(option("lg-tv", TargetKind.TV), option("cast", TargetKind.CHROMECAST))

        val shown = screensWithDevices(own, offered)

        assertEquals(listOf("dlna-1", "cast"), shown.present.map { it.id })
    }
}
