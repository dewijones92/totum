package com.dewijones92.totum.pins

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.parts.PartRequests
import com.dewijones92.totum.ui.library.LibraryPage
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

data class PinIconTap(val key: String, val locked: Boolean)

object PinIconTaps {
    private val waiting = AtomicReference<PinIconTap?>(null)

    val isWaiting: Boolean get() = waiting.get() != null

    fun tapped(tap: PinIconTap) = waiting.set(tap)

    fun take(): PinIconTap? = waiting.getAndSet(null)
}

class PinIcons(private val container: AppContainer) {

    fun play(context: Context, tap: PinIconTap, openPlayer: () -> Unit) {
        val key = tap.key
        val pin = container.pinStore.find(key) ?: container.recentActions.find(key)
        if (pin == null) {
            Diag.warn(TAG, "home-screen icon $key is no longer pinned; nothing played")
            container.teller.failed(context.getString(R.string.pin_gone), TAG)
            return
        }
        container.applicationScope.launch {
            val played = container.pinPlayer.play(pin, from = "its home-screen icon", local = tap.locked)
            if (tap.locked) lockOver(key, played)
            if (played is PinPlayed.Started && played.showsPicture) {
                Diag.log(TAG, "$key is a video; opening the player")
                openPlayer()
            }
        }
    }

    fun refuseTheOpenDoor(context: Context, key: String) {
        if (!container.kidLock.locked.value) PartRequests.open(LibraryPage.HOME)
        container.applicationScope.launch {
            val shortcuts = container.homeScreenShortcuts
            val movedNow = shortcuts?.moveOldIcons("an old way in was used").orEmpty()
            val renewed = shortcuts?.hasRenewed(key) == true
            val known = container.pinStore.find(key) != null || container.recentActions.find(key) != null
            Diag.log(
                TAG,
                "dewidebug a link for a pin came in by the open door; nothing started " +
                    "(known here=$known, its icon renewed=$renewed, icons moved now=${movedNow.size})",
            )
            val words = when {
                !known -> R.string.pin_gone
                renewed -> R.string.pin_icon_renewed
                else -> R.string.pin_icon_old
            }
            container.teller.failed(context.getString(words), TAG)
        }
    }

    private fun lockOver(key: String, played: PinPlayed) {
        if (played is PinPlayed.Started) {
            container.kidLock.lock("home-screen icon $key (picture=${played.showsPicture})")
        } else {
            Diag.warn("kidlock", "locked icon $key did not start ($played); not locking")
        }
    }

    private companion object {
        const val TAG = "pin"
    }
}
