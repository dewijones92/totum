package com.dewijones92.totum.ui.player

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimerState
import kotlin.time.Duration

internal enum class FullscreenControlGroup(@param:StringRes val labelRes: Int) {
    SOUND_AND_SPEED(R.string.fullscreen_group_sound_and_speed),
    PICTURE_AND_CAPTIONS(R.string.fullscreen_group_picture_and_captions),
    PLAYBACK_AND_TOOLS(R.string.fullscreen_group_playback_and_tools),
    CHAPTERS(R.string.chapters_title),
    ACTIONS(R.string.fullscreen_group_actions),
}

internal sealed interface FullscreenPlacement {
    data object OverlayBar : FullscreenPlacement

    data object ControlsSheetHeader : FullscreenPlacement

    data class ControlsSheet(val group: FullscreenControlGroup) : FullscreenPlacement

    data class OverlayAndSheet(val group: FullscreenControlGroup) : FullscreenPlacement

    data class WindowedOnly(val reason: String) : FullscreenPlacement

    val isReachableInFullscreen: Boolean
        get() = when (this) {
            OverlayBar,
            ControlsSheetHeader,
            is ControlsSheet,
            is OverlayAndSheet,
            -> true
            is WindowedOnly -> false
        }

    val sheetGroup: FullscreenControlGroup?
        get() = when (this) {
            is ControlsSheet -> group
            is OverlayAndSheet -> group
            OverlayBar,
            ControlsSheetHeader,
            is WindowedOnly,
            -> null
        }
}

internal data class PlayerControlAvailability(
    val hasQualityChoices: Boolean = false,
    val hasAudioTrackChoices: Boolean = false,
    val hasSubtitles: Boolean = false,
    val canListenOrWatch: Boolean = false,
    val hasSinger: Boolean = false,
    val hasVolumes: Boolean = false,
    val hasTrail: Boolean = false,
    val hasMoments: Boolean = false,
    val hasKidLock: Boolean = false,
    val hasChapters: Boolean = false,
    val hasWatchActions: Boolean = false,
    val hasScreenTargets: Boolean = false,
    val hasCast: Boolean = true,
    val hasMore: Boolean = false,
    val hasLock: Boolean = false,
)

/** What a control asks of whatever plays the item, so that it can say when that is not given (ADR 362). */
internal sealed interface AsksFor {
    data class Feature(val feature: PlayerFeature) : AsksFor

    data class Nothing(val reason: String) : AsksFor
}

private val WORKS_EVERYWHERE = AsksFor.Nothing("every player starts, stops and goes to a place")
private val DONE_BY_THIS_PHONE = AsksFor.Nothing("this phone does it, whatever plays the item")

internal sealed interface PlayerControl {
    val fullscreenPlacement: FullscreenPlacement

    val asksFor: AsksFor

    fun isAvailable(availability: PlayerControlAvailability): Boolean

    companion object {
        val all: List<PlayerControl> =
            StageControl.entries +
                SoundSpeedControl.entries +
                PictureCaptionControl.entries +
                PlaybackToolControl.entries +
                SheetActionControl.entries
    }
}

internal enum class StageControl(override val fullscreenPlacement: FullscreenPlacement) : PlayerControl {
    DISMISS(
        FullscreenPlacement.WindowedOnly(
            "Fullscreen returns to the player via Exit fullscreen instead of closing the player",
        ),
    ),
    TRANSPORT(FullscreenPlacement.OverlayBar),
    SEEK_BAR(FullscreenPlacement.OverlayBar),
    FULLSCREEN(FullscreenPlacement.OverlayBar),
    GESTURE_LOCK(FullscreenPlacement.OverlayBar),
    SWIPES_SWITCH(FullscreenPlacement.OverlayBar),
    ;

    override val asksFor: AsksFor
        get() = when (this) {
            TRANSPORT, SEEK_BAR -> WORKS_EVERYWHERE
            DISMISS, FULLSCREEN, GESTURE_LOCK, SWIPES_SWITCH -> DONE_BY_THIS_PHONE
        }

    override fun isAvailable(availability: PlayerControlAvailability): Boolean = when (this) {
        DISMISS, TRANSPORT, SEEK_BAR, FULLSCREEN -> true
        GESTURE_LOCK, SWIPES_SWITCH -> availability.hasLock
    }
}

internal enum class SoundSpeedControl(override val fullscreenPlacement: FullscreenPlacement) : PlayerControl {
    SPEED(FullscreenPlacement.OverlayAndSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    SKIP_SILENCE(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    VOLUME_BOOST(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    AUDIO_TRACK(FullscreenPlacement.OverlayAndSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    LISTEN_WATCH(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    SINGER(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    VOLUMES(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.SOUND_AND_SPEED)),
    ;

    override val asksFor: AsksFor
        get() = when (this) {
            SPEED -> AsksFor.Feature(PlayerFeature.SPEED)
            SKIP_SILENCE -> AsksFor.Feature(PlayerFeature.SKIP_SILENCE)
            VOLUME_BOOST -> AsksFor.Feature(PlayerFeature.BOOST)
            AUDIO_TRACK -> AsksFor.Feature(PlayerFeature.SOUND_TRACK)
            LISTEN_WATCH -> AsksFor.Feature(PlayerFeature.LISTEN_OR_WATCH)
            SINGER, VOLUMES -> AsksFor.Nothing("a karaoke song is another file for each, and any player takes a file")
        }

    override fun isAvailable(availability: PlayerControlAvailability): Boolean = when (this) {
        SPEED, SKIP_SILENCE, VOLUME_BOOST -> true
        AUDIO_TRACK -> availability.hasAudioTrackChoices
        LISTEN_WATCH -> availability.canListenOrWatch
        SINGER -> availability.hasSinger
        VOLUMES -> availability.hasVolumes
    }
}

internal enum class PictureCaptionControl(override val fullscreenPlacement: FullscreenPlacement) : PlayerControl {
    QUALITY(FullscreenPlacement.OverlayAndSheet(FullscreenControlGroup.PICTURE_AND_CAPTIONS)),
    SUBTITLES(FullscreenPlacement.OverlayAndSheet(FullscreenControlGroup.PICTURE_AND_CAPTIONS)),
    ;

    override val asksFor: AsksFor
        get() = when (this) {
            QUALITY -> AsksFor.Feature(PlayerFeature.QUALITY)
            SUBTITLES -> AsksFor.Feature(PlayerFeature.CAPTIONS)
        }

    override fun isAvailable(availability: PlayerControlAvailability): Boolean = when (this) {
        QUALITY -> availability.hasQualityChoices
        SUBTITLES -> availability.hasSubtitles
    }
}

internal enum class PlaybackToolControl(override val fullscreenPlacement: FullscreenPlacement) : PlayerControl {
    SLEEP_TIMER(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    REPEAT(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    AUTO_PLAY_NEXT(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    FAST_START(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    SAVE_MOMENT(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    TRAIL(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    KID_LOCK(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.PLAYBACK_AND_TOOLS)),
    ;

    override val asksFor: AsksFor
        get() = when (this) {
            AUTO_PLAY_NEXT -> AsksFor.Feature(PlayerFeature.AUTO_PLAY_NEXT)
            FAST_START -> AsksFor.Feature(PlayerFeature.FAST_START)
            SLEEP_TIMER, REPEAT -> AsksFor.Nothing("whoever keeps the queue does it, this phone or the Pi")
            SAVE_MOMENT, TRAIL, KID_LOCK -> DONE_BY_THIS_PHONE
        }

    override fun isAvailable(availability: PlayerControlAvailability): Boolean = when (this) {
        SLEEP_TIMER, REPEAT, AUTO_PLAY_NEXT, FAST_START -> true
        SAVE_MOMENT -> availability.hasMoments
        TRAIL -> availability.hasTrail
        KID_LOCK -> availability.hasKidLock
    }
}

internal enum class SheetActionControl(override val fullscreenPlacement: FullscreenPlacement) : PlayerControl {
    CHAPTERS(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.CHAPTERS)),
    WATCH_ACTIONS(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.ACTIONS)),
    PLAY_ON_SCREEN(FullscreenPlacement.ControlsSheetHeader),
    CAST(FullscreenPlacement.ControlsSheetHeader),
    MORE_OPTIONS(FullscreenPlacement.ControlsSheet(FullscreenControlGroup.ACTIONS)),
    ;

    override val asksFor: AsksFor
        get() = when (this) {
            CHAPTERS -> WORKS_EVERYWHERE
            WATCH_ACTIONS, PLAY_ON_SCREEN, CAST, MORE_OPTIONS -> DONE_BY_THIS_PHONE
        }

    override fun isAvailable(availability: PlayerControlAvailability): Boolean = when (this) {
        CHAPTERS -> availability.hasChapters
        WATCH_ACTIONS -> availability.hasWatchActions
        PLAY_ON_SCREEN -> availability.hasScreenTargets
        CAST -> availability.hasCast
        MORE_OPTIONS -> availability.hasMore
    }
}

internal val WindowedQuickStripControls: List<PlayerControl> = listOf(
    PlaybackToolControl.TRAIL,
    SoundSpeedControl.LISTEN_WATCH,
    SoundSpeedControl.SINGER,
    SoundSpeedControl.VOLUMES,
    SoundSpeedControl.SPEED,
    SoundSpeedControl.VOLUME_BOOST,
    SoundSpeedControl.SKIP_SILENCE,
    PlaybackToolControl.SLEEP_TIMER,
    PlaybackToolControl.SAVE_MOMENT,
)

internal val WindowedSecondaryControls: List<PlaybackToolControl> = listOf(
    PlaybackToolControl.AUTO_PLAY_NEXT,
    PlaybackToolControl.REPEAT,
    PlaybackToolControl.FAST_START,
    PlaybackToolControl.KID_LOCK,
)

internal fun fullscreenSheetControls(group: FullscreenControlGroup): List<PlayerControl> =
    PlayerControl.all.filter { it.fullscreenPlacement.sheetGroup == group }

internal fun fullscreenSheetHeaderControls(): List<PlayerControl> =
    PlayerControl.all.filter { it.fullscreenPlacement == FullscreenPlacement.ControlsSheetHeader }

internal fun visibleFullscreenGroups(
    availability: PlayerControlAvailability,
): List<Pair<FullscreenControlGroup, List<PlayerControl>>> =
    FullscreenControlGroup.entries.mapNotNull { group ->
        val items = fullscreenSheetControls(group).filter { it.isAvailable(availability) }
        if (items.isEmpty()) null else group to items
    }

@Suppress("LongParameterList")
@Stable
internal data class PlayerSurfaceControls(
    val state: PlaybackState,
    val settings: VideoSettings,
    val quality: QualityControl,
    val sleepTimer: State<SleepTimerState>,
    val toggles: PlaybackToggles,
    val watchActions: WatchActions,
    val onStartSleep: (Duration) -> Unit,
    val onStopSleepAfterItem: () -> Unit,
    val onCancelSleep: () -> Unit,
    val onSetSpeed: (Float) -> Unit,
    val onSeekTo: (SeekAsk) -> Unit,
    val onMore: (() -> Unit)?,
    /** Null when there are no words to sing, or a picture is showing that has them. */
    val onSing: (() -> Unit)? = null,
) {
    /** Fast start is one way to fetch a YouTube video for this phone, and does nothing for anything else. */
    val fastStartCounts: Boolean get() = state.sending == null && quality.streamsFromYouTube

    fun availability(
        hasTrail: Boolean = false,
        hasMoments: Boolean = false,
        hasScreenTargets: Boolean = false,
        hasLock: Boolean = false,
    ): PlayerControlAvailability = PlayerControlAvailability(
        hasQualityChoices = quality.options.size > 1,
        hasAudioTrackChoices = quality.audioTracks.count { it.languageCode != null } > 1,
        hasSubtitles = settings.subtitles.isNotEmpty(),
        canListenOrWatch = quality.offersListenOrWatch(state.hasVideo, state.hasPictureTrack),
        hasSinger = toggles.singer != null,
        hasVolumes = toggles.volumes != null,
        hasTrail = hasTrail,
        hasMoments = hasMoments,
        hasKidLock = toggles.onKidLock != null,
        hasChapters = state.chapters.isNotEmpty(),
        hasWatchActions = state.kind == MediaKind.VIDEO && watchActions.canAct,
        hasScreenTargets = hasScreenTargets,
        hasCast = true,
        hasMore = onMore != null,
        hasLock = hasLock,
    )
}
