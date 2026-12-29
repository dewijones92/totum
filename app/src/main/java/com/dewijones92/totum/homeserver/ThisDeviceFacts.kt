package com.dewijones92.totum.homeserver

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.telephony.TelephonyManager
import com.dewijones92.totum.BuildConfig
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.downloads.freeSpaceForDownloads
import java.net.Inet4Address
import java.util.Locale
import java.util.TimeZone

private const val TABLET_WIDTH_DP = 600
private const val WHOLE = 100

/** What this device can say of itself without asking for a permission. It is told to the owner's home server alone. */
internal fun factsOfThisDevice(context: Context): DeviceFacts {
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    return DeviceFacts(
        kind = kindOf(context),
        model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        android = Build.VERSION.RELEASE,
        totum = BuildConfig.VERSION_NAME,
        battery = (level * WHOLE / scale.coerceAtLeast(1)).takeIf { level >= 0 && scale > 0 },
        charging = battery?.let { it.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 },
        freeBytes = freeSpaceForDownloads(context),
        network = networkOf(context),
        homeAddress = homeAddressOf(context),
        timeZone = TimeZone.getDefault().id,
        country = context.getSystemService(TelephonyManager::class.java)?.networkCountryIso.orEmpty()
            .uppercase(Locale.ROOT),
    )
}

private fun kindOf(context: Context): String {
    val mode = context.getSystemService(UiModeManager::class.java)?.currentModeType
    return when {
        mode == Configuration.UI_MODE_TYPE_TELEVISION -> DeviceFacts.TV
        context.resources.configuration.smallestScreenWidthDp >= TABLET_WIDTH_DP -> DeviceFacts.TABLET
        else -> DeviceFacts.PHONE
    }
}

private fun networkOf(context: Context): String {
    val networks = context.getSystemService(ConnectivityManager::class.java) ?: return ""
    val now = networks.getNetworkCapabilities(networks.activeNetwork) ?: return ""
    return when {
        now.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> DeviceFacts.WIFI
        now.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> DeviceFacts.MOBILE
        else -> ""
    }
}

/** Its address on the Wi-Fi it is on. A VPN's own address is not one, and neither is one that the internet can see. */
private fun homeAddressOf(context: Context): String {
    val networks = context.getSystemService(ConnectivityManager::class.java) ?: return ""

    @Suppress("DEPRECATION")
    val wifi = networks.allNetworks.firstOrNull { network ->
        val can = networks.getNetworkCapabilities(network)
        can?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
            !can.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    } ?: return ""
    return networks.getLinkProperties(wifi)?.linkAddresses.orEmpty().map { it.address }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress.orEmpty()
}
