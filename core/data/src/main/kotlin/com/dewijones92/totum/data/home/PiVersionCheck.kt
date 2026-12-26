package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.data.update.AppVersion

public sealed interface PiVersionVerdict {
    public val reason: String

    public data class Fine(override val reason: String) : PiVersionVerdict

    public data class Apart(val problem: HomeProblem, override val reason: String) : PiVersionVerdict

    public data class PhoneBehind(val pi: AppVersion, override val reason: String) : PiVersionVerdict
}

public object PiVersionCheck {
    public const val KEY: String = "pi-version"
    public const val BANNER_AT_BUILD_NUMBERS_APART: Int = 10

    public fun judge(phone: String?, pi: String?, routesMissed: List<String> = emptyList()): PiVersionVerdict {
        val byVersion = judgeByVersion(phone, pi)
        if (routesMissed.isEmpty()) return byVersion
        val named = routesMissed.joinToString(", ")
        if (byVersion is PiVersionVerdict.PhoneBehind) {
            return byVersion.copy(reason = "${byVersion.reason} (it also answered \"no such route\" for $named)")
        }
        return PiVersionVerdict.Apart(
            HomeProblem(KEY, HomeSeverity.WARNING, missedWording(phone, pi, named)),
            "the Pi answered \"no such route\" for $named, so it is older than this phone needs " +
                "(by version: ${byVersion.reason})",
        )
    }

    private fun judgeByVersion(phone: String?, pi: String?): PiVersionVerdict {
        if (phone.isNullOrBlank()) return PiVersionVerdict.Fine("the phone did not say its version")
        if (pi.isNullOrBlank()) return PiVersionVerdict.Fine("the Pi did not say its version (an older build)")
        val ours = AppVersion.parse(phone)
            ?: return PiVersionVerdict.Fine("the phone's version \"$phone\" is not a numbered release")
        val theirs = AppVersion.parse(pi)
            ?: return PiVersionVerdict.Fine("the Pi's version \"$pi\" is not a numbered release")
        if (theirs > ours) {
            return PiVersionVerdict.PhoneBehind(
                theirs,
                "the phone is $ours and the Pi $theirs: the Pi is newer, so GitHub is asked whether the phone has " +
                    "an update",
            )
        }
        val apart = ours.buildNumbersApart(theirs)
            ?: return PiVersionVerdict.Apart(
                HomeProblem(KEY, HomeSeverity.WARNING, wording(ours, theirs)),
                "the phone is $ours and the Pi $theirs, which are not on the same release line",
            )
        if (apart < BANNER_AT_BUILD_NUMBERS_APART) {
            return PiVersionVerdict.Fine(
                "the phone is $ours and the Pi $theirs: $apart build number(s) apart, banner starts at " +
                    "$BANNER_AT_BUILD_NUMBERS_APART"
            )
        }
        return PiVersionVerdict.Apart(
            HomeProblem(KEY, HomeSeverity.WARNING, wording(ours, theirs)),
            "the phone is $ours and the Pi $theirs: $apart build numbers apart, banner starts at " +
                "$BANNER_AT_BUILD_NUMBERS_APART",
        )
    }

    private fun missedWording(phone: String?, pi: String?, routes: String): String {
        val phoneSays = phone?.takeIf { it.isNotBlank() } ?: "an unknown version"
        val piSays = pi?.takeIf { it.isNotBlank() } ?: "an unknown version"
        return "⚠️ The home server needs updating: it does not know $routes (the Pi runs Totum $piSays, " +
            "${DeviceWord.thisDevice} runs $phoneSays)"
    }

    private fun wording(phone: AppVersion, pi: AppVersion): String =
        "⚠️ The Pi runs Totum $pi but ${DeviceWord.thisDevice} runs $phone: what is new here may not work " +
            "until the Pi is updated"
}
