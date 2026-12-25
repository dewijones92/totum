package com.dewijones92.totum.support

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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

    fun shell(command: String) {
        instrumentation.uiAutomation.executeShellCommand(command).close()
    }

    /** Both radios off, waiting until the OS stops reporting a validated network. */
    fun goOffline() {
        online.noticeNetwork()
        unmetered.noticeNetwork()
        shell("svc wifi disable")
        shell("svc data disable")
        // The callbacks are asynchronous; acting before the OS has settled races the very state
        // the test is about.
        runBlocking {
            withTimeoutOrNull(OFFLINE_TIMEOUT_MS) { while (hasNetwork()) delay(POLL_MS) }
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
     * On 2026-12-25 an emulator's mobile data was up and never reached the internet. The app rightly would not stream,
     * and the test failed as if the switch to sound were at fault. Asked while still on Wi-Fi, so that switching mobile
     * data off and on again uses up none of the time the test is about.
     */
    fun haveMobileDataReady() {
        check(mobileData.bringBack()) {
            "DeviceRadios: this device's mobile data is at fault, not the app: it does not reach the internet. This " +
                "test streams on it, and ${RadioRecovery.ATTEMPTS} attempts of ${RadioRecovery.WAIT_MS}ms, in this " +
                "test or an earlier one, did not bring it back"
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

    private val mobileData = recovery({ standbyMobileData.reachesTheInternet }, radios = listOf("data"))

    private fun recovery(hasNetwork: () -> Boolean, radios: List<String> = listOf("wifi", "data")) = RadioRecovery(
        enable = { radios.forEach { shell("svc $it enable") } },
        disable = { radios.forEach { shell("svc $it disable") } },
        hasNetwork = hasNetwork,
        pause = { Thread.sleep(it) },
        log = { Log.w("dewidebug", "DeviceRadios: $it") },
    )

    /** Mobile data is not the active network while Wi-Fi is up, so its state is only told to a listener. */
    private class StandbyMobileData : ConnectivityManager.NetworkCallback() {
        @Volatile
        var reachesTheInternet = false
            private set

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            reachesTheInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        override fun onLost(network: Network) {
            reachesTheInternet = false
        }
    }

    private val standbyMobileData by lazy {
        StandbyMobileData().also { listener ->
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            instrumentation.targetContext.getSystemService(ConnectivityManager::class.java)
                .registerNetworkCallback(request, listener)
        }
    }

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
