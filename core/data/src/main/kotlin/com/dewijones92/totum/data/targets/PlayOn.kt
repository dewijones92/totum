package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.DeviceWord

public data class PlayOnOption(
    val target: Target,
    val power: TargetPower = TargetPower.ON,
    val switchedOnByHand: Boolean = false,
    val startsApp: Boolean = false,
    val canSwitchOff: Boolean = false,
    val plays: TargetPlays = TargetPlays.ANYTHING,
) {
    val id: String get() = target.id
    val isPhone: Boolean get() = target.kind == TargetKind.PHONE
    val wakesWhenPicked: Boolean get() = power == TargetPower.ASLEEP && !switchedOnByHand

    val offersSwitchOff: Boolean get() = mayBeSwitchedOff(canSwitchOff, power)
    val hint: PlayOnHint
        get() = when {
            plays == TargetPlays.JELLYFIN_ONLY ->
                if (power == TargetPower.ASLEEP) PlayOnHint.JELLYFIN_NOT_OPEN else PlayOnHint.JELLYFIN_ONLY
            power != TargetPower.ASLEEP -> PlayOnHint.NONE
            switchedOnByHand -> PlayOnHint.SWITCH_ON_BY_HAND
            startsApp -> PlayOnHint.STARTS_WHEN_PICKED
            else -> PlayOnHint.WAKES_WHEN_PICKED
        }
}

/** Also while it wakes, and while nobody knows. */
private fun mayBeSwitchedOff(canSwitchOff: Boolean, power: TargetPower) = canSwitchOff && power != TargetPower.ASLEEP

public val TargetState.offersSwitchOff: Boolean get() = mayBeSwitchedOff(canSwitchOff, power)

public enum class PlayOnHint {
    NONE,
    WAKES_WHEN_PICKED,
    STARTS_WHEN_PICKED,
    SWITCH_ON_BY_HAND,
    JELLYFIN_ONLY,
    JELLYFIN_NOT_OPEN,
}

public object PlayOn {

    public val phone: Target get() = Target(TargetColours.PHONE_ID, "This ${DeviceWord.word}", TargetKind.PHONE)

    /** Those that can be played on and steered from where this phone is. */
    public fun reachable(
        listed: List<TargetState>,
        atHome: Boolean,
        homeServerAnswers: Boolean,
    ): List<TargetState> = listed.filter {
        atHome || it.target.kind.reachableAway || it.target.fromAnywhere && homeServerAnswers
    }

    public fun options(
        listed: List<TargetState>,
        atHome: Boolean,
        homeServerAnswers: Boolean = atHome,
    ): List<PlayOnOption> {
        val devices = reachable(listed, atHome, homeServerAnswers)
            .map { PlayOnOption(it.target, it.power, it.switchedOnByHand, it.startsApp, it.canSwitchOff, it.plays) }
        return listOf(PlayOnOption(phone)) + devices
    }

    public fun atHome(homeServerAnswered: Boolean, onUnmeteredNetwork: Boolean): Boolean =
        homeServerAnswered && onUnmeteredNetwork

    public fun resolve(lastUsed: String?, options: List<PlayOnOption>): PlayOnOption =
        options.firstOrNull { it.id == lastUsed } ?: options.first()

    public fun destination(lastUsed: String?, options: List<PlayOnOption>): String? =
        resolve(lastUsed, options).takeUnless { it.isPhone }?.id

    public fun playingNow(listed: List<TargetState>): Map<String, Target> = buildMap {
        listed.forEach { state ->
            val itemId = state.current?.item?.itemId
            if (state.playing && itemId != null) putIfAbsent(itemId, state.target)
        }
    }

    public fun why(lastUsed: String?, options: List<PlayOnOption>, atHome: Boolean): String {
        val chosen = resolve(lastUsed, options)
        return when {
            lastUsed == null || lastUsed == chosen.id -> "last used ${chosen.target.label}"
            !atHome -> "last used $lastUsed, but not at home, so ${chosen.target.label}"
            else -> "last used $lastUsed, but it is not listed, so ${chosen.target.label}"
        }
    }
}
