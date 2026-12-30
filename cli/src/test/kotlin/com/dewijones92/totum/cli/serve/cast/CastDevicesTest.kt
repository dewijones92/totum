package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.Command
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.TakesFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class CastDevicesTest {

    private val tmp = Files.createTempDirectory("cast-devices").toFile()

    private fun streams() = PiStreams(ProcessedSound("ffmpeg-not-run") { null }, "http://pi:8771", 8771)

    private fun devices(
        cast: String? = null,
        airplay: String? = null,
        dlna: String? = null,
        first: String? = null,
        kodi: String? = null,
    ) = knownDevicesFrom(
        knownCastsFrom(cast),
        knownCastsFrom(airplay),
        knownCastsFrom(dlna),
        first,
        kodi = knownCastsFrom(kodi),
    )

    @Test
    fun `one name in two lists is one device, driven over Chromecast first unless it says otherwise`() {
        val list = devices(cast = "LG TV=192.168.0.219@20:28:bc:6b:f7:f8", airplay = "LG TV=192.168.0.219")

        assertEquals(listOf("lg-tv"), list.map { it.id })
        assertEquals(listOf(CastProtocol.CHROMECAST, CastProtocol.AIRPLAY), list.single().order)
        assertEquals("20:28:bc:6b:f7:f8", list.single().mac)
        assertEquals(
            listOf(CastProtocol.AIRPLAY, CastProtocol.CHROMECAST),
            devices(
                cast = "LG TV=192.168.0.219",
                airplay = "LG TV=192.168.0.219",
                first = "LG TV=airplay"
            ).single().order,
        )
    }

    @Test
    fun `a first protocol the device does not have is ignored, and an unknown word is no preference`() {
        assertEquals(
            listOf(CastProtocol.CHROMECAST),
            devices(cast = "TV=1.2.3.4", first = "TV=dlna").single().order,
        )
        assertEquals(
            listOf(CastProtocol.CHROMECAST, CastProtocol.DLNA),
            devices(cast = "TV=1.2.3.4", dlna = "TV=http://1.2.3.4:1/d.xml", first = "TV=bluetooth").single().order,
        )
    }

    @Test
    fun `a DLNA address keeps its URL, its host is where a wake would look, and its port is a wake probe`() {
        val device = devices(dlna = "Kodi=http://192.168.0.211:1285/@aa:bb:cc:dd:ee:ff").single()

        assertEquals("http://192.168.0.211:1285/", device.addresses.getValue(CastProtocol.DLNA).host)
        assertEquals("192.168.0.211", device.host)
        assertEquals("aa:bb:cc:dd:ee:ff", device.mac)
        assertEquals("dlna (wake aa:bb:cc:dd:ee:ff)", device.describe())
    }

    @Test
    fun `one device that Kodi and DLNA both reach is one target driven over Kodi first`() {
        val device = devices(
            kodi = "Kodi=192.168.0.211:8080@aa:bb:cc:dd:ee:ff",
            dlna = "Kodi=http://192.168.0.211:1285/"
        )
            .single()

        assertEquals(listOf(CastProtocol.KODI, CastProtocol.DLNA), device.order)
        assertEquals("kodi+dlna (wake aa:bb:cc:dd:ee:ff)", device.describe())
        assertEquals("192.168.0.211", device.host)
        assertEquals(
            listOf(CastProtocol.DLNA, CastProtocol.KODI),
            devices(kodi = "Kodi=1.1.1.1:8080", dlna = "Kodi=http://1.1.1.1:1285/", first = "Kodi=dlna").single().order,
        )
    }

    @Test
    fun `a Kodi only device keeps its host without the JSON-RPC port, and each protocol gets its own control`() =
        runBlocking {
            val device = devices(kodi = "Kodi=192.168.0.211:8080", dlna = "Kodi=http://192.168.0.211:1285/").single()
            val source = CastDeviceSource(
                listOf(device),
                streams(),
                places = CastPlaces(tmp, File(tmp, "airplay"), kodiCredentials = File(tmp, "kodi.txt")),
            )

            assertTrue(source.controlFor(device, CastProtocol.KODI) is KodiControl)
            assertTrue(source.controlFor(device, CastProtocol.DLNA) is DlnaControl)
            assertTrue(source.controlFor(device, CastProtocol.KODI).keepsAddressesPrivate)
            assertEquals("192.168.0.211", devices(kodi = "Kodi=192.168.0.211:8080").single().host)
        }

    @Test
    fun `a device that takes no pictures is told so by the control in use`() = runBlocking {
        val sound = Stub(true, CastFormat.HLS, showsPictures = false)
        val picture = Stub(true, CastFormat.HLS)
        val both = FirstReachableControl("TV", listOf(CastProtocol.KODI to sound, CastProtocol.DLNA to picture))

        assertFalse(both.showsPictures)
        sound.answers = false
        both.reachable()
        assertTrue(both.showsPictures)
    }

    @Test
    fun `the captions are those of the control in use`() = runBlocking {
        val lists = Stub(true, CastFormat.DASH, lists = true)
        val other = Stub(true, CastFormat.HLS)
        val both = FirstReachableControl("TV", listOf(CastProtocol.CHROMECAST to lists, CastProtocol.DLNA to other))
        var told = 0
        both.onTracks = { told++ }

        lists.onTracks()
        other.onTracks()
        both.captions(2)

        assertTrue(both.listsCaptions)
        assertEquals(1, told)
        assertEquals(listOf("captions=2"), lists.calls)
        lists.answers = false
        both.reachable()
        assertFalse(both.listsCaptions)
    }

    @Test
    fun `listing the configured devices every minute logs the count once`() = runBlocking {
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            val source = CastDeviceSource(devices(cast = "Chromecast Ultra=1.1.1.1"), streams())

            repeat(4) { source.find(false) }

            assertEquals(1, logged.count { "configured 1 cast target(s)" in it })
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }
    }

    @Test
    fun `devices found over AirPlay or DLNA are TVs on the wire, a kind every older phone knows`() = runBlocking {
        val found = CastDeviceSource(
            devices(
                cast = "Chromecast Ultra=1.1.1.1",
                airplay = "Apple TV=2.2.2.2",
                dlna = "Kodi=http://3.3.3.3:1285/",
            ),
            streams(),
        ).find(false)

        assertEquals(listOf(TargetKind.CHROMECAST, TargetKind.TV, TargetKind.TV), found.map { it.target.kind })
        assertEquals(listOf("chromecast-ultra", "apple-tv", "kodi"), found.map { it.target.id })
        val oldKinds = setOf("SPEAKER", "TV", "CHROMECAST", "PHONE")
        found.forEach {
            val wire = TargetsJson.encodeToString(Target.serializer(), it.target)
            assertTrue(wire, oldKinds.any { kind -> wire.contains("\"kind\":\"$kind\"") })
        }
    }

    @Test
    fun `each device is built with the control its protocol needs, and the player asks that control for its format`() =
        runBlocking {
            val found = CastDeviceSource(
                devices(airplay = "Apple TV=2.2.2.2", dlna = "Kodi=http://3.3.3.3:1285/"),
                streams(),
                places = CastPlaces(tmp, File(tmp, "airplay"), airplayHelper = "/x/airplay_helper.py"),
            ).find(false)

            val kits = found.map { it.kit() }

            assertEquals(2, kits.size)
            assertTrue(File(tmp, "airplay").isDirectory)
        }

    @Test
    fun `a DLNA or AirPlay device is never handed an address that carries a key, a Chromecast keeps its rule`() =
        runBlocking {
            val device = devices(
                cast = "TV=1.1.1.1",
                airplay = "TV=1.1.1.1",
                dlna = "TV=http://1.1.1.1:1/d.xml"
            ).single()
            val source = CastDeviceSource(listOf(device), streams())

            assertFalse(source.controlFor(device, CastProtocol.CHROMECAST).keepsAddressesPrivate)
            assertTrue(source.controlFor(device, CastProtocol.AIRPLAY).keepsAddressesPrivate)
            assertTrue(source.controlFor(device, CastProtocol.DLNA).keepsAddressesPrivate)
            val both = FirstReachableControl(
                "TV",
                listOf(
                    CastProtocol.CHROMECAST to Stub(true, CastFormat.DASH),
                    CastProtocol.DLNA to Stub(true, CastFormat.HLS)
                )
            )
            assertFalse(both.keepsAddressesPrivate)
        }

    private class Stub(
        var answers: Boolean,
        override val format: CastFormat,
        override val showsPictures: Boolean = true,
        lists: Boolean = false,
    ) : CastControl {
        val calls = mutableListOf<String>()
        override val listsCaptions: Boolean = lists
        override var onTracks: () -> Unit = {}
        override fun captions(trackId: Int?) {
            calls += "captions=$trackId"
        }
        override var onEnded: (Boolean) -> Unit = {}
        override var onLost: (String) -> Unit = {}
        override var onStartMissed: (Long) -> Unit = {}
        override suspend fun reachable() = answers.also { calls += "reachable=$it" }
        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
            calls += "load $url"
        }
        override fun pause(paused: Boolean) {
            calls += "pause=$paused"
        }
        override fun seek(positionMs: Long) {
            calls += "seek"
        }
        override fun volume(percent: Int) {
            calls += "volume=$percent"
        }
        override fun volumePercent(): Int? = null
        override fun stop() {
            calls += "stop"
        }
        override fun release() {
            calls += "release"
        }
        override fun reading(): CastReading? = null
        override fun load(what: CastLoad) {
            calls += "file ${what.file?.kind}"
        }
        override fun takes(file: FileKind): TakesFile = TakesFile.As("$format")
    }

    @Test
    fun `a whole file is offered to the protocol in use and loaded there as a file`() = runBlocking {
        val cast = Stub(false, CastFormat.DASH)
        val airplay = Stub(true, CastFormat.HLS)
        val both = FirstReachableControl(
            "LG TV",
            listOf(CastProtocol.CHROMECAST to cast, CastProtocol.AIRPLAY to airplay)
        )
        val kind = FileKind("video/mp4", "hvc1")
        both.reachable()

        val taken = both.takes(kind)
        both.load(CastLoad("u", kind.type, "T", 0, picture = true, file = FileFacts(kind, bytes = 9)))

        assertEquals(TakesFile.As("HLS"), taken)
        assertEquals(listOf("reachable=true", "file video/mp4 hvc1"), airplay.calls)
    }

    @Test
    fun `a device with two protocols uses the first that answers, and tells the player its format`() = runBlocking {
        val cast = Stub(false, CastFormat.DASH)
        val airplay = Stub(true, CastFormat.HLS)
        val both = FirstReachableControl(
            "LG TV",
            listOf(CastProtocol.CHROMECAST to cast, CastProtocol.AIRPLAY to airplay)
        )

        assertEquals(CastFormat.DASH, both.format)
        assertEquals(NoOriginal.THIS_WAY_CANNOT_CARRY_IT, both.takesNone)
        assertTrue(both.reachable())
        both.load("u", "t", "T", 0, picture = false)
        both.pause(true)

        assertEquals(CastFormat.HLS, both.format)
        assertNull(both.takesNone)
        assertEquals(listOf("reachable=false"), cast.calls.filterNot { it == "stop" })
        assertEquals(listOf("reachable=true", "load u", "pause=true"), airplay.calls)
    }

    @Test
    fun `the protocol that last answered is tried first, and a switch stops what the old one held`() = runBlocking {
        val cast = Stub(true, CastFormat.DASH)
        val airplay = Stub(true, CastFormat.HLS)
        val both = FirstReachableControl(
            "LG TV",
            listOf(CastProtocol.CHROMECAST to cast, CastProtocol.AIRPLAY to airplay)
        )
        both.reachable()
        cast.answers = false

        assertTrue(both.reachable())

        assertEquals(listOf("reachable=true", "reachable=false", "stop"), cast.calls)
        assertEquals(CastFormat.HLS, both.format)
        cast.answers = true
        both.reachable()
        assertEquals("reachable=true", airplay.calls.last())
        assertEquals(CastFormat.HLS, both.format)
    }

    @Test
    fun `with no protocol answering the device is not reachable, and an end from one not in use is ignored`() =
        runBlocking {
            val cast = Stub(false, CastFormat.DASH)
            val airplay = Stub(false, CastFormat.HLS)
            val both = FirstReachableControl(
                "TV",
                listOf(CastProtocol.CHROMECAST to cast, CastProtocol.AIRPLAY to airplay)
            )
            val ended = mutableListOf<Boolean>()
            val missed = mutableListOf<Long>()
            both.onEnded = { ended += it }
            both.onStartMissed = { missed += it }

            assertFalse(both.reachable())
            airplay.onEnded(false)
            cast.onEnded(true)
            airplay.onStartMissed(1_000)
            cast.onStartMissed(2_000)

            assertEquals(listOf(true), ended)
            assertEquals("the same for a start it missed", listOf(2_000L), missed)
        }

    @Test
    fun `pairing needs the device configured, and runs the helper with the credentials file under the data dir`() {
        val said = mutableListOf<String>()
        val ran = mutableListOf<List<String>>()
        val env = mapOf(
            "TOTUM_AIRPLAY_TARGETS" to "LG TV=192.168.0.219",
            "TOTUM_DATA" to tmp.path,
            "TOTUM_AIRPLAY_HELPER" to "/opt/totum/airplay_helper.py",
        )

        val refused = airPlayPair(Command.AirPlayPair("Bedroom", null), said::add, env::get) { 0 }
        val code = airPlayPair(Command.AirPlayPair("lg tv", "1234"), said::add, env::get) {
            ran += it
            0
        }

        assertEquals(1, refused)
        assertTrue(said.first(), said.first().contains("not in TOTUM_AIRPLAY_TARGETS"))
        assertEquals(0, code)
        val command = ran.single()
        assertEquals(
            listOf("python3", "/opt/totum/airplay_helper.py", "pair", "192.168.0.219", "--credentials"),
            command.take(5),
        )
        assertEquals(File(tmp, "airplay/airplay-lg-tv.json").path, command[5])
        assertTrue(command.contains("--pin=1234"))
        val saidBesidesTheRandomFolder = said.joinToString().replace(tmp.path, "")
        assertFalse(saidBesidesTheRandomFolder, saidBesidesTheRandomFolder.contains("1234"))
    }

    @Test
    fun `a kind this build does not know cannot be read, so a Pi never reports a kind newer than the old ones`() {
        val wire = """{"id":"x","label":"X","kind":"AIRPLAY"}"""

        assertThrows(kotlinx.serialization.SerializationException::class.java) {
            TargetsJson.decodeFromString(Target.serializer(), wire)
        }
    }
}
