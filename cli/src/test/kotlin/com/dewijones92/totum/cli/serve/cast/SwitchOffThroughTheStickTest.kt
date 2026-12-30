package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.power.DevicePower
import com.dewijones92.totum.cli.serve.power.FakeAdb
import com.dewijones92.totum.cli.serve.power.FakeSsapServer
import com.dewijones92.totum.cli.serve.power.OffAnswer
import com.dewijones92.totum.cli.serve.power.OkWebOsDial
import com.dewijones92.totum.cli.serve.power.SilentAfterTls
import com.dewijones92.totum.cli.serve.power.WebOsKey
import com.dewijones92.totum.cli.serve.power.WebOsKeys
import com.dewijones92.totum.data.targets.TargetPower
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** A TV with a stick shown on it, when the TV's own webOS says nothing. */
class SwitchOffThroughTheStickTest {

    @get:Rule val tmp = TemporaryFolder()

    private val tv = FakeSsapServer()
    private val adb = FakeAdb()
    private val events = Collections.synchronizedList(mutableListOf<String>())
    private val now = AtomicLong(0)
    private val castPort = ServerSocket(0)

    @Before
    fun setUp() {
        adb.wakefulness = "mWakefulness=Awake"
        thread(isDaemon = true, name = "cast-port") {
            while (!castPort.isClosed) runCatching { castPort.accept().close() }
        }
    }

    @After
    fun tearDown() {
        castPort.close()
        tv.close()
    }

    private fun tvWhoseWebOsIs(url: String): DevicePower {
        val webosDir = tmp.newFolder("webos")
        WebOsKeys(File(webosDir, "webos-lg-tv.json")).write(WebOsKey(tv.clientKey, null))
        val devices = knownDevicesFrom(
            chromecast = emptyList(),
            airplay = emptyList(),
            dlna = listOf(KnownCasts("LG TV", "127.0.0.1:${castPort.localPort}", null)),
            kodi = listOf(KnownCasts("Kodi", "127.0.0.1:1")),
        )
        val config = PowerConfig(
            webos = knownCastsFrom("LG TV=127.0.0.1").associateBy { castIdOf(it.name) },
            adb = adbTargetsFrom("Kodi=192.168.0.211:5555|the Fire Stick"),
            shownOn = shownOnFrom("Kodi=LG TV@HDMI_1"),
            webosDir = webosDir,
            shell = adb,
            dialFor = { OkWebOsDial(listOf(url), connectMs = CONNECT_MS, patientMs = CONNECT_MS) },
            timing = PowerTiming(pause = { now.addAndGet(it) }, clock = { now.get() }, watches = false),
        )
        return DevicePowers(devices, config, emptyList()).powerFor(devices.first { it.name == "LG TV" })!!
    }

    @Test
    fun `a TV whose webOS says nothing is switched off through the stick shown on it`() = runBlocking {
        adb.onSleepKey = {
            events += "sleep"
            castPort.close()
        }
        adb.onWakeKey = { events += "wake" }
        SilentAfterTls().use { mute ->
            val power = tvWhoseWebOsIs(mute.url)
            assertTrue(power.canSwitchOff)

            assertEquals(OffAnswer.Off, power.switchOff())

            assertEquals(TargetPower.ASLEEP, power.power)
            assertEquals("a sleep, and no wake after it", listOf("sleep"), events)
            assertTrue("webOS got its second try first: ${mute.handshakes}", mute.handshakes >= 2)
        }
    }

    @Test
    fun `a TV that may still be on after both ways is not called off`() = runBlocking {
        adb.onSleepKey = { events += "sleep" }
        SilentAfterTls().use { mute ->
            val power = tvWhoseWebOsIs(mute.url)

            assertEquals(OffAnswer.Asked, power.switchOff())

            assertEquals(TargetPower.ON, power.power)
            assertEquals(listOf("sleep"), events)
        }
    }

    @Test
    fun `a stick that is asleep itself cannot tell the TV, and no key is sent to it`() = runBlocking {
        adb.wakefulness = "mWakefulness=Asleep"
        adb.onSleepKey = { events += "sleep" }
        adb.onWakeKey = { events += "wake" }
        SilentAfterTls().use { mute ->
            val failed = tvWhoseWebOsIs(mute.url).switchOff() as OffAnswer.Failed

            assertTrue(failed.why, "its certificate came and nothing after it" in failed.why)
            assertTrue(failed.why, "Kodi is asleep, so it cannot tell the TV" in failed.why)
            assertEquals(emptyList<String>(), events)
        }
    }

    @Test
    fun `a TV that shows its screen saver is not off, so the stick is asked when webOS refuses`() = runBlocking {
        tv.powerState = "Screen Saver"
        tv.turnOffAnswer = FakeSsapServer.TurnOff.REFUSE
        adb.onSleepKey = {
            events += "sleep"
            tv.powerState = "Active Standby"
        }

        assertEquals(OffAnswer.Off, tvWhoseWebOsIs(tv.url).switchOff())

        assertEquals(listOf("sleep"), events)
    }

    @Test
    fun `a TV that webOS switches off leaves the stick alone`() = runBlocking {
        adb.onSleepKey = { events += "sleep" }

        assertEquals(OffAnswer.Off, tvWhoseWebOsIs(tv.url).switchOff())

        assertEquals(emptyList<String>(), events)
    }

    private companion object {
        const val CONNECT_MS = 1_000L
    }
}
