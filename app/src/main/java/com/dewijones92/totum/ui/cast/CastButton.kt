package com.dewijones92.totum.ui.cast

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.mediarouter.app.MediaRouteButton
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.rememberAskOrOpenSettings
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext

/**
 * The standard Cast button. It manages its own visibility — invisible until a
 * Cast device is on the network — and renders nothing at all when Google Play
 * Services / the Cast framework aren't available (e.g. a non-GMS device), so it's
 * safe to place unconditionally.
 */
@Composable
fun CastButton(modifier: Modifier = Modifier, onDark: Boolean = false) {
    val context = LocalContext.current
    val available = remember {
        runCatching { CastContext.getSharedInstance(context) }
            .onFailure {
                Diag.warn(
                    "cast",
                    "dewidebug the Cast button is hidden: the Cast framework would not start [" +
                        "${com.dewijones92.totum.playback.cast.PlayServices.describe(context)}]",
                    it,
                )
            }
            .isSuccess
    }
    if (!available) return
    val button = remember { arrayOfNulls<MediaRouteButton>(1) }
    val nearby = LocalNearbyDevices.current
    val vpnActive = nearby?.vpnActive?.collectAsStateWithLifecycle()?.value == true
    val allowClickOnce = remember { booleanArrayOf(false) }
    val searchGuard = rememberVpnSearchGuard("cast-button", vpnActive) {
        allowClickOnce[0] = true
        button[0]?.let { it.post { it.performClick() } }
    }
    val ask = rememberAskOrOpenSettings(LOCAL_NETWORK) { granted ->
        Diag.log("cast", "local network access ${if (granted) "granted" else "refused"} when Cast was tapped")
        if (granted) button[0]?.let { it.post { it.performClick() } }
    }
    val askNow = rememberUpdatedState(ask)
    val vpnActiveNow = rememberUpdatedState(vpnActive)
    val warnVpnNow = rememberUpdatedState(searchGuard::requestOpen)
    val closeWarnNow = rememberUpdatedState(searchGuard::onClosed)
    AndroidView(
        factory = { ctx ->
            runCatching {
                val themed = if (onDark) ContextThemeWrapper(ctx, R.style.ThemeOverlay_Totum_CastOnDark) else ctx
                LocalNetworkCastButton(
                    context = themed,
                    ask = { askNow.value() },
                    shouldWarnVpn = {
                        if (allowClickOnce[0]) {
                            allowClickOnce[0] = false
                            closeWarnNow.value()
                            false
                        } else {
                            vpnActiveNow.value
                        }
                    },
                    warnVpn = { warnVpnNow.value() },
                )
                    .also { CastButtonFactory.setUpMediaRouteButton(themed, it) }
                    .also { button[0] = it }
            }.getOrElse { View(ctx) }
        },
        modifier = modifier,
    )
}

@SuppressLint("ViewConstructor")
private class LocalNetworkCastButton(
    context: Context,
    private val ask: () -> Unit,
    private val shouldWarnVpn: () -> Boolean,
    private val warnVpn: () -> Unit,
) : MediaRouteButton(context) {
    override fun performClick(): Boolean {
        if (needsLocalNetwork(context)) {
            Diag.log("cast", "Cast tapped without local network access; asking for it before looking for TVs")
            ask()
            return true
        }
        if (shouldWarnVpn()) {
            warnVpn()
            return true
        }
        return super.performClick()
    }
}

internal fun needsLocalNetwork(context: Context): Boolean =
    Build.VERSION.SDK_INT >= ANDROID_17 &&
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

private const val ANDROID_17 = 37
internal const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
