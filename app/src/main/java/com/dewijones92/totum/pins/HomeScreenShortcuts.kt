package com.dewijones92.totum.pins

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.scale
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.parts.HomeIconActivity
import com.dewijones92.totum.ui.common.kindWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class HomeScreenShortcuts(private val context: Context) {
    private val moving = Mutex()
    private val renewed = ConcurrentHashMap.newKeySet<String>()

    fun hasRenewed(key: String): Boolean = key in renewed


    val canPin: Boolean get() = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    suspend fun requestPin(pin: Pin, lockOnOpen: Boolean = false): Boolean {
        if (!canPin) {
            Diag.warn("pin", "this launcher does not accept pinned shortcuts; ${pin.key} stays in the app only")
            return false
        }
        val asked = ShortcutManagerCompat.requestPinShortcut(context, shortcut(pin, artwork(pin), lockOnOpen), null)
        Diag.log(
            "pin",
            "asked the launcher to pin ${pin.key} (lock on open=$lockOnOpen) -> accepted the request=$asked"
        )
        return asked
    }

    fun requestPin(door: HomeScreenDoor): Boolean {
        val asked = canPin && ShortcutManagerCompat.requestPinShortcut(context, shortcut(door), null)
        Diag.log("pin", "dewidebug asked the launcher to pin ${door.key} (can pin=$canPin) -> accepted=$asked")
        return asked
    }

    fun refresh(door: HomeScreenDoor) {
        val done = runCatching { ShortcutManagerCompat.updateShortcuts(context, listOf(shortcut(door))) }
        Diag.log("pin", "dewidebug home-screen icon ${door.key} brought up to date, where there is one: $done")
    }

    private fun shortcut(door: HomeScreenDoor): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, door.key)
            .setShortLabel(door.label.take(SHORT_LABEL))
            .setLongLabel(door.label.take(LONG_LABEL))
            .setIcon(door.icon)
            .setIntent(door.intent)
            .build()

    suspend fun publish(pins: List<Pin>, recent: List<Pin> = emptyList()) {
        val room = dynamicShortcutRoom(ShortcutManagerCompat.getMaxShortcutCountPerActivity(context))
        val shown = appIconShortcuts(pins, recent, room)
        val shortcuts = shown.map { shortcut(it, artwork(it)) }
        val ok = runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts) }
            .onFailure { Diag.warn("pin", "could not publish app-icon shortcuts", it) }
            .getOrDefault(false)
        recent.firstOrNull()?.takeIf { newest -> shown.any { it.key == newest.key } }?.let {
            ShortcutManagerCompat.reportShortcutUsed(context, it.key)
        }
        Diag.log(
            "pin",
            "app-icon shortcuts: ${shortcuts.size} published=$ok (room for $room dynamic, so the static ones " +
                "stay in the launcher's first four) from ${recent.size} recent and ${pins.size} pinned " +
                "[${shown.joinToString { it.key }}]",
        )
    }

    private fun labelOf(pin: Pin, lockOnOpen: Boolean): String {
        val kind = context.getString(pin.kindWords()).substringBefore(' ')
        return (if (lockOnOpen) LOCK_MARK else "") + "$kind ${pin.titleThrough(ItemShields)}"
    }

    private fun shortcut(pin: Pin, art: Bitmap?, lockOnOpen: Boolean = false): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, if (lockOnOpen) "${pin.key}$LOCKED_SUFFIX" else pin.key)
            .setShortLabel(labelOf(pin, lockOnOpen).take(SHORT_LABEL))
            .setLongLabel(labelOf(pin, lockOnOpen).take(LONG_LABEL))
            .setIcon(
                art?.let(IconCompat::createWithBitmap) ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            )
            .setIntent(
                HomeIconActivity.intent(context, deepLink(pin.key, lockOnOpen)),
            )
            .build()

    suspend fun moveOldIcons(why: String, among: Int = ShortcutManagerCompat.FLAG_MATCH_PINNED): Set<String> =
        withContext(Dispatchers.IO) {
            moving.withLock {
                val old = runCatching { ShortcutManagerCompat.getShortcuts(context, among) }.getOrDefault(emptyList())
                    .filter { keyFrom(it.intent.data) != null && it.intent.component?.className == OPEN_DOOR }
                if (old.isEmpty()) return@withLock emptySet()
                val moved = runCatching {
                    ShortcutManagerCompat.updateShortcuts(context, old.map(::behindTheClosedDoor))
                }
                Diag.log("pin", "dewidebug ${old.size} home-screen icon(s) of an older Totum moved, $why: $moved")
                val keys = old.mapNotNull { keyFrom(it.intent.data) }.toSet()
                if (moved.getOrDefault(false)) keys.also { renewed.addAll(it) } else emptySet()
            }
        }

    private fun behindTheClosedDoor(old: ShortcutInfoCompat): ShortcutInfoCompat {
        val key = requireNotNull(keyFrom(old.intent.data))
        return ShortcutInfoCompat.Builder(context, old.id)
            .setShortLabel(old.shortLabel)
            .setLongLabel(old.longLabel ?: old.shortLabel)
            .setIntent(HomeIconActivity.intent(context, deepLink(key, locksOnOpen(old.intent.data))))
            .build()
    }

    private suspend fun artwork(pin: Pin): Bitmap? {
        val url = pin.artUrlThrough(ItemShields)
        if (url == null) {
            Diag.log("pin", "app icon for ${pin.key}: has its own picture=${pin.artUrl != null}")
            return null
        }
        val request = ImageRequest.Builder(context).data(url).size(ICON_PX).allowHardware(false).build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
        if (bitmap == null) Diag.log("pin", "no artwork for ${pin.key}; using the app icon")
        return bitmap?.let(::squared)
    }

    private fun squared(source: Bitmap): Bitmap {
        val side = minOf(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        return Bitmap.createBitmap(source, left, top, side, side).scale(ICON_PX, ICON_PX)
    }

    companion object {
        private const val SCHEME = "totum"
        private const val HOST = "pin"
        private const val SHORT_LABEL = 24
        private const val LONG_LABEL = 60
        private const val ICON_PX = 192

        private val OPEN_DOOR = MainActivity::class.java.name
        private const val LOCK = "lock"
        private const val LOCKED_SUFFIX = "#locked"
        private const val LOCK_MARK = "👶 "

        fun deepLink(key: String, lockOnOpen: Boolean = false): Uri =
            Uri.Builder().scheme(SCHEME).authority(HOST).appendPath(key)
                .apply { if (lockOnOpen) appendQueryParameter(LOCK, "1") }
                .build()

        fun locksOnOpen(uri: Uri?): Boolean = keyFrom(uri) != null && uri?.getQueryParameter(LOCK) == "1"

        fun keyFrom(uri: Uri?): String? =
            uri?.takeIf { it.scheme == SCHEME && it.host == HOST }?.pathSegments?.firstOrNull()
    }
}

fun appIconShortcuts(pins: List<Pin>, recent: List<Pin>, room: Int): List<Pin> =
    (recent.take(RECENT_FIRST) + pins.asReversed() + recent.drop(RECENT_FIRST)).distinctBy { it.key }.take(room)

fun dynamicShortcutRoom(launcherMax: Int): Int = launcherMax.coerceAtMost(DYNAMIC_SHORTCUTS)

private const val DYNAMIC_SHORTCUTS = 1
private const val RECENT_FIRST = 2
