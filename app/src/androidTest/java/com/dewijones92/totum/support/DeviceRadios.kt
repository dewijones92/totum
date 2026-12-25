package com.dewijones92.totum.support

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turning this device's radios off, and knowing when the OS agrees.
 *
 * One copy for every test that needs it, because getting it wrong looks like a pass. Three tests
 * now take a device offline and each had its own version of these six lines.
 *
 * **The radios go off, not a packet filter.** `iptables -j DROP` leaves Android reporting the
 * network as VALIDATED, so every connectivity-aware path — `NetworkCallback`, wait-for-online,
 * "retry when back" — carries on believing it is connected and is never exercised. That cost a day
 * on 2026-07-31: the filtered run looked like a successful reproduction while leaving the code
 * under test untouched. `svc wifi disable` is what makes the OS agree.
 */
object DeviceRadios {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    /** Starts [command] and does not wait for it, so the next one can overtake it. [switch] waits. */
    fun shell(command: String) {
        instrumentation.uiAutomation.executeShellCommand(command).close()
    }

    /**
     * Runs [commands] one after the other, each to its end.
     *
     * On 2026-12-25 mobile data stayed on for the whole of [goOffline]'s wait. The commands were only started then, and
     * [goOnline] had started "data enable" a moment before "data disable", so most likely the older one ended last.
     */
    internal fun switch(vararg commands: String) = commands.forEach { read(it) }

    /** Runs [command] to its end, and gives what it printed. */
    internal fun read(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    /**
     * Both radios off, waiting until the OS stops reporting a validated network. Fails, and names the network, if one
     * is still there after that. Mobile data goes first, so that it cannot take over when Wi-Fi goes.
     */
    fun goOffline() {
        online.noticeNetwork()
        unmetered.noticeNetwork()
        switch("svc data disable", "svc wifi disable")
        // The callbacks are asynchronous; acting before the OS has settled races the very state
        // the test is about.
        val offline = runBlocking {
            withTimeoutOrNull(OFFLINE_TIMEOUT_MS) {
                while (hasNetwork()) delay(POLL_MS)
                true
            }
        }
        check(offline == true) {
            "DeviceRadios: this device is at fault, not the app: both radios were switched off, and " +
                "${OFFLINE_TIMEOUT_MS}ms later ${activeNetwork()}"
        }
    }

    /**
     * Both radios back on, **waiting until the OS agrees** — the mirror of [goOffline].
     *
     * The wait is the whole point and it was missing, which made this the asymmetry that mattered.
     * Turning the radios off blocked until the OS stopped reporting a validated network; turning
     * them back on returned immediately, so the next test began while Android still believed it was
     * offline. `PlayRoute` then correctly refused to stream — *"not downloaded and there is no
     * network"* — and the failure surfaced as "the torrent never started playing", nowhere near the
     * test that had actually left the device that way.
     *
     * It failed four CI runs in a row and never once here: re-validating a network is slower on a
     * cold emulator, so locally the race was simply won every time. Diagnosed 2026-08-07 from the
     * trail the failure now prints, which named the refusal outright.
     */
    fun goOnline() {
        check(online.bringBack()) {
            "DeviceRadios: the device's network did not come back, in this test or an earlier one, after " +
                "${RadioRecovery.ATTEMPTS} attempts of " +
                "${RadioRecovery.WAIT_MS}ms, so every later test that needs one would fail for this reason, " +
                "not its own (2026-11-25: Wi-Fi switched back on 1.3 s after being switched off never reconnected; " +
                "six later tests failed and none of them said why)"
        }
    }

    /**
     * Both radios on, and the phone on Wi-Fi: for a test whose subject is leaving Wi-Fi.
     *
     * [goOnline] is not enough there, because mobile data satisfies it. On 2026-12-24 an emulator's Wi-Fi was broken
     * from its start and mobile data stood in for it: one test of leaving Wi-Fi failed as if the app were at fault, and
     * on two other emulators like it another passed without leaving anything.
     */
    fun goOntoWifi() {
        check(unmetered.bringBack()) {
            "DeviceRadios: this device's Wi-Fi is at fault, not the app: ${activeNetwork()}. This test starts on " +
                "Wi-Fi, and ${RadioRecovery.ATTEMPTS} attempts of ${RadioRecovery.WAIT_MS}ms, in this test or an " +
                "earlier one, did not bring it back"
        }
    }

    /**
     * Mobile data that reaches the internet, waiting behind Wi-Fi: for a test that leaves Wi-Fi and then streams.
     *
     * On 2026-12-25 an emulator never connected mobile data at all. The app rightly would not stream, and the test
     * failed as if the switch to sound were at fault. `tools/ci/emulator-ready.py` cures that before any test
     * (ADR 273).
     *
     * So this only switches mobile data on, waits once, and names the device. Switching it off and on again cured
     * none of the emulators that had the fault. No test can bring it about, because it needs the SIM to be loaded
     * anew. Asked while still on Wi-Fi, so that the wait uses up none of the time the test is about.
     */
    fun haveMobileDataReady() {
        check(mobileData.bringBack()) {
            "DeviceRadios: this device's mobile data is at fault, not the app: it does not reach the internet. This " +
                "test streams on it, and it was waited for once, for ${RadioRecovery.WAIT_MS}ms, in this test or an " +
                "earlier one"
        }
    }

    private fun activeNetwork(): String {
        val caps = activeCapabilities() ?: return "it has no network"
        val kind = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            else -> "another kind of network"
        }
        return "it is on $kind (metered=${!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)}, " +
            "reaches the internet=${caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)})"
    }

    // One of each for the whole run, so a network that is gone for good is waited for once.
    private val online = recovery(::hasNetwork)
    private val unmetered = recovery(::hasUnmeteredNetwork)

    private val mobileData = recovery(
        hasNetwork = { mobileDataReachesTheInternet(read("dumpsys connectivity")) },
        radios = listOf("data"),
        attempts = 1,
    )

    private fun recovery(
        hasNetwork: () -> Boolean,
        radios: List<String> = listOf("wifi", "data"),
        attempts: Int = RadioRecovery.ATTEMPTS,
    ) = RadioRecovery(
        enable = { radios.forEach { switch("svc $it enable") } },
        disable = { radios.forEach { switch("svc $it disable") } },
        hasNetwork = hasNetwork,
        pause = { Thread.sleep(it) },
        log = { Log.w("dewidebug", "DeviceRadios: $it") },
        attempts = attempts,
    )

    private fun hasUnmeteredNetwork(): Boolean {
        val caps = activeCapabilities() ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** What the app itself consults, so a test can assert the device really is offline. */
    fun hasNetwork(): Boolean =
        activeCapabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    private fun activeCapabilities(): NetworkCapabilities? {
        val manager = instrumentation.targetContext.getSystemService(ConnectivityManager::class.java) ?: return null
        return manager.activeNetwork?.let(manager::getNetworkCapabilities)
    }

    private const val OFFLINE_TIMEOUT_MS = 15_000L
    private const val POLL_MS = 200L
}

/**
 * Whether Android's own list of networks, `dumpsys connectivity`, has mobile data that reached the internet.
 *
 * The app cannot be asked: behind Wi-Fi mobile data is a background network, and Android tells an app without
 * CHANGE_NETWORK_STATE nothing about those. `IS_VALIDATED` in the same line is a score, not the capability.
 */
internal fun mobileDataReachesTheInternet(networks: String): Boolean =
    Regex("""nc\{\[ Transports: CELLULAR Capabilities: \S*\bVALIDATED\b""").containsMatchIn(networks)
