package com.dewijones92.totum.kidlock

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.CastTarget
import com.dewijones92.totum.cast.MediaRouterTvConnector
import com.dewijones92.totum.cast.isOn
import com.dewijones92.totum.cast.settleCastHandOver
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.google.android.gms.cast.framework.CastContext

internal fun kidTvFor(c: AppContainer, context: Context): KidTv = KidTv(
    store = SharedPrefsKidTvStore(context),
    pins = { c.pinStore.pins.value },
    ports = KidTvPorts(
        connector = MediaRouterTvConnector(context, CastTarget.starts),
        castDevice = CastTarget.device,
        isOn = CastTarget.starts::isOn,
        play = { pin -> c.pinPlayer.play(pin, from = "the Kid TV button", local = true) },
        pause = { c.playbackController.setPlaying(false) },
        endCast = { endCurrentCast(context) },
        startingLabel = { title, tv -> context.getString(R.string.kidtv_starting, title, tv) },
        settleHandOver = { settleCastHandOver(c.operations, before = "the playlist") },
    ),
    lock = c.kidLock,
    operations = c.operations,
    scope = c.applicationScope,
)

private fun endCurrentCast(context: Context) {
    runCatching { CastContext.getSharedInstance(context).sessionManager.endCurrentSession(true) }
        .onFailure { Diag.warn("kidlock", "could not end the cast session", it) }
}
