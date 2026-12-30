package com.dewijones92.totum.data.targets

public enum class PlayerFeature {
    SPEED,
    SKIP_SILENCE,
    AUTO_PLAY_NEXT,
    FAST_START,
    EXPLORE,
    RELATED,
    COMMENTS,
}

public enum class Unavailable {
    NOT_OFFERED_BY_DEVICE,
    PLAYS_THE_PICTURE,
    PHONE_ONLY_SETTING,
    LOADS_ON_THIS_PHONE_ONLY,
}

public fun TargetState.unavailable(feature: PlayerFeature): Unavailable? = when (feature) {
    PlayerFeature.SPEED -> Unavailable.NOT_OFFERED_BY_DEVICE
    PlayerFeature.SKIP_SILENCE -> when {
        target.kind == TargetKind.OWN_DEVICE -> Unavailable.NOT_OFFERED_BY_DEVICE
        else -> Unavailable.PLAYS_THE_PICTURE.takeUnless { offersSkipSilence }
    }
    PlayerFeature.AUTO_PLAY_NEXT, PlayerFeature.FAST_START, PlayerFeature.EXPLORE -> Unavailable.PHONE_ONLY_SETTING
    PlayerFeature.RELATED, PlayerFeature.COMMENTS -> Unavailable.LOADS_ON_THIS_PHONE_ONLY
}

public fun TargetState.unavailableFeatures(): Map<PlayerFeature, Unavailable> =
    PlayerFeature.entries.mapNotNull { feature -> unavailable(feature)?.let { feature to it } }.toMap()

public enum class VolumeWording { HARDWARE, SOFTWARE, PERCENT_ONLY }

public val TargetState.volumeWording: VolumeWording
    get() = when (volumeMode) {
        VolumeMode.HARDWARE -> VolumeWording.HARDWARE
        VolumeMode.SOFTWARE -> VolumeWording.SOFTWARE
        null -> VolumeWording.PERCENT_ONLY
    }

public sealed interface DockPlayer {
    public data class Remote(val state: TargetState) : DockPlayer

    public data object Phone : DockPlayer
}

public fun List<TargetState>.dockPlayerFor(selected: String?): DockPlayer =
    barFor(selected)?.let { DockPlayer.Remote(it) } ?: DockPlayer.Phone
