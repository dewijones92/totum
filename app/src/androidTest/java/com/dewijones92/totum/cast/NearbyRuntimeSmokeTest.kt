package com.dewijones92.totum.cast

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.playback.cast.CastVpnCheck
import com.dewijones92.totum.playback.cast.airplay.AirPlayCrypto
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpXml
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.cast.CAST_VPN_BANNER_TAG
import com.dewijones92.totum.ui.cast.CAST_VPN_SETTINGS_TAG
import com.dewijones92.totum.ui.cast.CastVpnWarningCard
import com.dewijones92.totum.ui.mainThreadScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Exercises Android-runtime boundaries (Apache Harmony XML parser, Android Keystore AES-GCM,
 * NsdManager/ConnectivityManager scanner lifecycle, and VPN warning UI) directly on Android so
 * desktop-JVM-vs-Android divergences are caught before any APK ships.
 */
class NearbyRuntimeSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun upnpXmlParsesOnAndroidHarmonyAndRefusesDoctype() {
        val xml = """<?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <friendlyName>Living Room TV</friendlyName><modelName>OLED99Z94LA</modelName>
            <serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>/AVTransport/control</controlURL></service>
            </serviceList></device></root>"""
        val device = UpnpDevice.parse(xml, "http://192.168.0.219:1285/desc.xml")
        assertEquals("Living Room TV", device.friendlyName)
        assertEquals("http://192.168.0.219:1285/AVTransport/control", device.service("AVTransport")?.controlUrl)

        val hostile = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><root>&e;</root>"""
        assertThrows(org.xml.sax.SAXException::class.java) { UpnpXml.parse(hostile) }
    }

    @Test
    fun airPlayCredentialStoreAndCryptoWorkOnAndroidRuntime() {
        val store = SharedPrefsAirPlayCredentialStore(context, prefsName = "totum_airplay_smoke_test")
        val key = "android-smoke-test-device"
        val creds = HapCredentials(
            ltpk = ByteArray(32) { (it + 1).toByte() },
            ltsk = ByteArray(32) { (it + 33).toByte() },
            atvId = "TEST-ATV".toByteArray(),
            clientId = "TEST-CLIENT".toByteArray(),
        )
        try {
            store.save(key, creds)
            assertEquals(creds, store.load(key))
        } finally {
            store.forget(key)
        }
        assertNull(store.load(key))

        val cipherKey = ByteArray(32) { it.toByte() }
        val nonce = ByteArray(12) { (it + 7).toByte() }
        val plain = "hello-android-jca".toByteArray()
        val sealed = AirPlayCrypto.chacha20Poly1305Encrypt(cipherKey, nonce, plain)
        val opened = AirPlayCrypto.chacha20Poly1305Decrypt(cipherKey, nonce, sealed)
        assertEquals("hello-android-jca", String(opened))
    }

    @Test
    fun androidNearbyScannerAndVpnCheckStartAndTearDownCleanly() {
        CastVpnCheck.isVpnBlockingLan(context)
        val scope = mainThreadScope()
        try {
            val scanner = AndroidNearbyScanner(
                context = context,
                homeTargets = MutableStateFlow(emptyList()),
                atHome = MutableStateFlow(false),
                scope = scope,
                ssdpScan = { _ -> emptyList() },
            )
            runBlocking {
                withTimeout(5_000L) {
                    scanner.devices.first()
                    scanner.vpnBlockingLan.first()
                }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun theScannerLooksForSpeakersOnlyWhileTheSearchIsWanted() {
        val wanted = MutableStateFlow(false)
        val searches = AtomicInteger()
        val scope = mainThreadScope()
        try {
            val scanner = AndroidNearbyScanner(
                context = context,
                homeTargets = MutableStateFlow(emptyList()),
                atHome = MutableStateFlow(false),
                scope = scope,
                searchWanted = wanted,
                ssdpScan = { _ -> emptyList<DiscoveredDevice>().also { searches.incrementAndGet() } },
            )
            scanner.devices.launchIn(scope)

            Thread.sleep(LONGER_THAN_A_START_MS)
            assertEquals("searches while paused", 0, searches.get())

            wanted.value = true
            composeRule.waitUntil(5_000L) { searches.get() > 0 }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun castVpnWarningCardShowsProminentBannerAndSettingsAction() {
        composeRule.setContent {
            TotumTheme {
                CastVpnWarningCard(device = "LG TV")
            }
        }
        composeRule.onNodeWithTag(CAST_VPN_BANNER_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(CAST_VPN_SETTINGS_TAG).assertIsDisplayed()
    }

    @Test
    fun vpnSettingsThatCannotOpenAreLoggedAndTheAppCarriesOn() {
        Breadcrumbs.clear()
        composeRule.setContent {
            val context = LocalContext.current
            val noSettings = remember(context) {
                object : ContextWrapper(context) {
                    override fun startActivity(intent: Intent): Unit = throw ActivityNotFoundException("none here")
                }
            }
            CompositionLocalProvider(LocalContext provides noSettings) {
                TotumTheme { CastVpnWarningCard(device = "LG TV") }
            }
        }

        composeRule.onNodeWithTag(CAST_VPN_SETTINGS_TAG).performClick()
        composeRule.waitForIdle()

        val said = Breadcrumbs.snapshot().map { it.message }
        assertTrue("$said", said.any { "the VPN settings could not be opened" in it })
        composeRule.onNodeWithTag(CAST_VPN_BANNER_TAG).assertIsDisplayed()
    }

    private companion object {
        const val LONGER_THAN_A_START_MS = 1_500L
    }
}
