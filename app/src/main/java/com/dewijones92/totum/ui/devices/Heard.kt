package com.dewijones92.totum.ui.devices

import com.dewijones92.totum.data.home.KnownDevice
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.update.AppVersion
import java.util.Locale

/** How long ago a device was last heard of. */
internal enum class Heard(val dot: String) {
    NOW("🟢"),
    TODAY("🟡"),
    LONG_AGO("⚪"),
    ;

    companion object {
        /** A device that is in use tells of itself every quarter of an hour. */
        private const val NOW_MS = 20 * 60_000L
        private const val DAY_MS = 86_400_000L

        fun of(lastMs: Long?, nowMs: Long): Heard = when {
            lastMs == null || nowMs - lastMs >= DAY_MS -> LONG_AGO
            nowMs - lastMs >= NOW_MS -> TODAY
            else -> NOW
        }
    }
}

/** The later of what the sign-in service saw of it and what it told itself. */
internal fun lastHeardMs(device: SignedInDevice, known: KnownDevice?): Long? =
    listOfNotNull(device.lastUsedMs, known?.toldAtMs).maxOrNull()

/** The newest Totum there is, when [totum] is older. A version that cannot be read is not judged. */
internal fun newerThan(totum: String, latest: AppVersion?, others: Collection<KnownDevice>): AppVersion? {
    val own = AppVersion.parse(totum) ?: return null
    val seen = others.mapNotNull { AppVersion.parse(it.facts.totum) }
    return (seen + listOfNotNull(latest)).maxOrNull()?.takeIf { it > own }
}

/** 🇬🇧 for GB. Anything that is not two letters has no flag. */
internal fun flagOf(country: String): String {
    val letters = country.uppercase(Locale.ROOT)
    if (letters.length != 2 || letters.any { it !in 'A'..'Z' }) return "🏳️"
    return letters.map { String(Character.toChars(FIRST_FLAG_LETTER + (it - 'A'))) }.joinToString("")
}

private const val FIRST_FLAG_LETTER = 0x1F1E6
