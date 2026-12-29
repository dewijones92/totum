package com.dewijones92.totum.playback.cast

import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.ACTION_CLEAR_SCREEN
import com.dewijones92.totum.playback.ACTION_SHOW_PICTURE_ON_SCREEN
import com.dewijones92.totum.playback.EXTRA_PICTURE_PATH
import com.dewijones92.totum.playback.EXTRA_PICTURE_TITLE
import com.dewijones92.totum.playback.EXTRA_SCREEN_ID
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import java.io.File
import java.util.concurrent.Executor

private const val TAG = CastControlBridge.TAG

/** A photo on a device in the place of the item, which [CastControlBridge] keeps waiting meanwhile. */
internal class PhotoInstead(private val io: Executor, private val onFailed: () -> Unit) {
    @Volatile private var upOn: CastControl? = null

    fun takesThePlaceOn(control: CastControl) {
        upOn = control
    }

    fun show(name: String, control: CastControl, make: (CastControl) -> CastLoad?) {
        io.execute {
            val load = runCatching { make(control) }
                .onFailure { Diag.warn(TAG, "dewidebug nearby photo $name could not be made ready", it) }
                .getOrNull()
            val isWanted = upOn === control
            Diag.log(TAG, "dewidebug nearby photo $name as ${load?.contentType} [wanted=$isWanted]")
            if (!isWanted) return@execute
            if (load == null) return@execute onFailed()
            runCatching {
                control.startsPaused = false
                control.load(load)
            }.onFailure {
                Diag.warn(TAG, "dewidebug nearby photo $name failed", it)
                onFailed()
            }
        }
    }

    fun takeAway() {
        val control = upOn ?: return
        upOn = null
        io.execute { control.tell("stop() of a photo") { stop() } }
    }

    /** Something else is there now. */
    fun forget() {
        upOn = null
    }

    fun isWhatEnded(control: CastControl, didFail: Boolean): Boolean {
        val isUp = upOn === control
        if (isUp && didFail) onFailed()
        return isUp
    }
}

/** The photos of the viewer on the nearby device that is connected. */
@UnstableApi
internal class NearbyPhotos(
    private val player: CastControlPlayer,
    private val streams: CastStreams,
    private val on: () -> DiscoveredDevice?,
) {
    /** False when the command is for another screen. */
    fun handles(action: String, args: Bundle): Boolean {
        val device = on()?.takeIf { it.id == args.getString(EXTRA_SCREEN_ID) } ?: return false
        when (action) {
            ACTION_CLEAR_SCREEN -> player.clearWhatIsShownInstead()
            ACTION_SHOW_PICTURE_ON_SCREEN ->
                show(args.getString(EXTRA_PICTURE_PATH), args.getString(EXTRA_PICTURE_TITLE).orEmpty(), device)
            else -> return false
        }
        return true
    }

    private fun show(path: String?, title: String, device: DiscoveredDevice) {
        val photo = path?.takeIf { it.isNotBlank() }?.let(::File)
        Diag.log(TAG, "dewidebug nearby photo ${photo?.name ?: "without a file"} goes to \"${device.name}\"")
        if (photo == null) return
        player.showInstead(photo.name) { control -> streams.still(photo, title, control, device.id) }
    }
}
