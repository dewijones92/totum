package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import com.dewijones92.totum.playback.cast.control.UpnpTime
import com.dewijones92.totum.playback.cast.control.UpnpXml
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class OneTapOnASlowTvTest {

    private class SlowTv(private val behind: UpnpHttp, private val answersAfterMs: Long) : UpnpHttp {
        val sent = CopyOnWriteArrayList<String>()
        val loads: List<String> get() = sent.filter { it.startsWith("load ") }.map { it.substringAfterLast('/') }

        override fun get(url: String): UpnpAnswer = behind.get(url)

        override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer {
            val action = actionIn(headers)
            when (action) {
                "SetAVTransportURI" -> sent += "load " + argument(body, "CurrentURI")
                "Play", "Pause", "Stop" -> sent += action
            }
            if (action == "SetAVTransportURI" || action == "Stop") Thread.sleep(answersAfterMs)
            return behind.post(url, headers, body)
        }
    }

    private class StandInKodi : UpnpHttp {
        private var uri = ""
        private var playing = false
        private var atMs = 0L
        private var since = 0L

        override fun get(url: String) = UpnpAnswer(
            200,
            "<root><device><friendlyName>TV</friendlyName><modelName>Kodi</modelName><serviceList><service>" +
                "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>" +
                "<controlURL>/av</controlURL></service></serviceList></device></root>",
        )

        @Synchronized
        override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer {
            val action = actionIn(headers)
            val now = System.currentTimeMillis()
            when (action) {
                "SetAVTransportURI" -> {
                    uri = argument(body, "CurrentURI")
                    playing = true
                    moveTo(0, now)
                }
                "Play" -> playing = true.also { moveTo(place(now), now) }
                "Pause" -> moveTo(place(now), now).also { playing = false }
                "Stop" -> uri = ""
                "Seek" -> moveTo(UpnpTime.parse(argument(body, "Target")) ?: 0, now)
            }
            val said = when (action) {
                "GetTransportInfo" -> "<CurrentTransportState>${state()}</CurrentTransportState>"
                "GetPositionInfo" ->
                    "<TrackURI>$uri</TrackURI><RelTime>${UpnpTime.format(place(now))}</RelTime>" +
                        "<TrackDuration>${UpnpTime.format(LENGTH_MS)}</TrackDuration>"
                else -> ""
            }
            return UpnpAnswer(200, "<e><Body><${action}Response>$said</${action}Response></Body></e>")
        }

        private fun state() = if (uri.isEmpty()) "STOPPED" else if (playing) "PLAYING" else "PAUSED_PLAYBACK"

        private fun place(now: Long) = if (playing) atMs + now - since else atMs

        private fun moveTo(placeMs: Long, now: Long) {
            atMs = placeMs
            since = now
        }
    }

    private data class Item(val file: String, val mime: String)

    private val told = CopyOnWriteArrayList<Boolean>()
    private var player: CastControlBridge<Item>? = null

    @After
    fun tidy() {
        player?.shutdown()
    }

    private fun within(limitMs: Long, what: String, met: () -> Boolean) {
        val until = System.currentTimeMillis() + limitMs
        while (!met()) {
            assertTrue("not within ${limitMs}ms: $what", System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }

    private fun aSessionOnTheTv(description: String, kodi: UpnpHttp) {
        val tv = SlowTv(kodi, SLOW_MS)
        val control = DlnaControl(description, "TV", http = kodi, loadHttp = tv)
        assertTrue(runBlocking { control.reachable() })
        val phone = CastControlBridge<Item>(
            itemMeta = { NearbyItemMeta(it.file, it.file, LENGTH_MS) },
            urlFor = { item, _ ->
                NearbyStream("$FILES/${item.file}", direct = true, picture = item.mime.startsWith("video"))
            },
            onStateChanged = {},
            onLost = {},
            onVolumeChanged = {},
            onStoppedThere = { told += it },
        ).also { player = it }
        fun tap(item: Item, atMs: Long) {
            phone.setMediaItems(listOf(item), startIndex = 0, startPositionMs = atMs)
            phone.prepare()
            phone.setPlayWhenReady(true)
        }
        val patience = 20_000L

        phone.attach(control)
        phone.whileAnotherFollows {
            phone.setPlayWhenReady(false)
            phone.setMediaItems(listOf(Item("gone.mp4", "video/mp4")), startIndex = 0, startPositionMs = 9_000)
            phone.prepare()
        }
        tap(Item("film.mp4", "video/mp4"), atMs = 20_000)
        within(patience, "the film is at its place") { phone.playsAt(20_000L..30_000L) }
        assertEquals("one tap, one load", listOf("film.mp4"), tv.loads)
        assertFalse("nothing was paused", "Pause" in tv.sent)

        tap(Item("song.mp3", "audio/mpeg"), atMs = 0)
        within(patience, "the song plays") { phone.playsAt(1_000L..10_000L) }
        assertEquals("the next item, one load", listOf("film.mp4", "song.mp3"), tv.loads)

        val before = phone.positionNow()
        kodi.post(
            checkNotNull(serviceOf(kodi, description)),
            mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$AV_TRANSPORT#Stop\""),
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
                "<u:Stop xmlns:u=\"$AV_TRANSPORT\"><InstanceID>0</InstanceID></u:Stop></s:Body></s:Envelope>",
        )
        within(patience, "the phone says it stopped there") { told.lastOrNull() == true }
        assertEquals("not an end", Player.STATE_READY, phone.snapshot().playbackState)
        assertFalse(phone.snapshot().playWhenReady)
        assertTrue("it waits at its place", phone.positionNow() in before - 1_500..before + 5_000)
        assertEquals("and nothing else is sent", 2, tv.loads.size)

        phone.setPlayWhenReady(true)
        within(patience, "it goes on from there") { phone.playsAt(before - 1_500..before + 12_000) }
        assertEquals(listOf("film.mp4", "song.mp3", "song.mp3"), tv.loads)
    }

    private fun CastControlBridge<Item>.playsAt(place: LongRange): Boolean =
        snapshot().let { it.playbackState == Player.STATE_READY && it.playWhenReady } && positionNow() in place

    private fun serviceOf(kodi: UpnpHttp, description: String): String? =
        UpnpDevice.parse(kodi.get(description).body, description).service("AVTransport")?.controlUrl

    @Test
    fun `on a TV that answers late, one tap is one load, and a stop on the TV is not an end`() =
        aSessionOnTheTv("http://tv/description.xml", StandInKodi())

    private companion object {
        const val LENGTH_MS = 60_000L
        const val SLOW_MS = 300L
        const val FILES = "http://pi/files"
        const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"

        fun actionIn(headers: Map<String, String>) =
            headers.getValue("SOAPACTION").trim('"').substringAfter('#')

        fun argument(body: String, name: String): String =
            UpnpXml.first(UpnpXml.parse(body).documentElement, name)?.textContent.orEmpty()
    }
}
