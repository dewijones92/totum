package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.update.AppVersion

public sealed interface PiVersionVerdict {
    public val reason: String

    public data class Fine(override val reason: String) : PiVersionVerdict

    public data class Apart(val problem: HomeProblem, override val reason: String) : PiVersionVerdict
}

public object PiVersionCheck {
    public const val KEY: String = "pi-version"
    public const val MAX_RELEASES_APART: Int = 1

    public fun judge(phone: String?, pi: String?): PiVersionVerdict {
        if (phone.isNullOrBlank()) return PiVersionVerdict.Fine("the phone did not say its version")
        if (pi.isNullOrBlank()) return PiVersionVerdict.Fine("the Pi did not say its version (an older build)")
        val ours = AppVersion.parse(phone)
            ?: return PiVersionVerdict.Fine("the phone's version \"$phone\" is not a numbered release")
        val theirs = AppVersion.parse(pi)
            ?: return PiVersionVerdict.Fine("the Pi's version \"$pi\" is not a numbered release")
        val apart = ours.releasesApart(theirs)
            ?: return PiVersionVerdict.Apart(
                HomeProblem(KEY, HomeSeverity.WARNING, wording(ours, theirs, null)),
                "the phone is $ours and the Pi $theirs, which are not on the same release line",
            )
        if (apart <= MAX_RELEASES_APART) {
            return PiVersionVerdict.Fine(
                "the phone is $ours and the Pi $theirs: $apart release(s) apart, within $MAX_RELEASES_APART"
            )
        }
        return PiVersionVerdict.Apart(
            HomeProblem(KEY, HomeSeverity.WARNING, wording(ours, theirs, apart)),
            "the phone is $ours and the Pi $theirs: $apart releases apart, more than $MAX_RELEASES_APART",
        )
    }

    private fun wording(phone: AppVersion, pi: AppVersion, apart: Int?): String {
        val gap = apart?.let { " ($it releases apart)" }.orEmpty()
        return if (phone > pi) {
            "⚠️ The Pi runs Totum $pi but this phone runs $phone$gap: what is new on the phone may not work " +
                "until the Pi is updated"
        } else {
            "⚠️ The Pi runs Totum $pi but this phone runs $phone$gap: update the phone"
        }
    }
}
