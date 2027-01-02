package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.media3.common.Player
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.CaptionsAsk
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.shownLengthMs
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.showsPause
import com.dewijones92.totum.targets.TargetDeck
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.RelatedState
import kotlin.time.Duration

@Suppress("TooManyFunctions")
interface PlayerActions {
    fun togglePlayPause()

    fun setPlaying(wanted: Boolean) = togglePlayPause()

    fun seekTo(positionMs: Long)

    fun seekBackward()

    fun seekForward()

    fun skipPrevious()

    fun skipNext()

    fun setSpeed(speed: Float)

    fun setSubtitleLanguage(languageCode: String?)

    fun setSkipSilence(enabled: Boolean)

    fun setVolumeBoost(boost: VolumeBoost)

    fun setRepeatMode(mode: RepeatMode)

    fun startSleep(duration: Duration)

    fun stopSleepAfterItem()

    fun cancelSleep()
}

@Suppress("LongParameterList")
@Composable
fun FullPlayerOverlay(
    state: PlaybackState,
    player: Player?,
    comments: CommentsState,
    replies: CommentReplies,
    related: RelatedState,
    watchActions: WatchActions,
    quality: QualityControl,
    sleepTimer: State<SleepTimerState>,
    onDismiss: () -> Unit,
    onPlayRelated: (MediaItem) -> Unit,
    actions: PlayerActions,
    onMore: (() -> Unit)?,
    toggles: PlaybackToggles,
    queue: QueueControls = QueueControls.None,
    lock: GestureLockControls? = null,
) = FullPlayerOverlay(
    state = state,
    player = player,
    comments = comments,
    replies = replies,
    related = related,
    watchActions = watchActions,
    quality = quality,
    sleepTimer = sleepTimer,
    onDismiss = onDismiss,
    onPlayRelated = onPlayRelated,
    onStartSleep = actions::startSleep,
    onStopSleepAfterItem = actions::stopSleepAfterItem,
    onCancelSleep = actions::cancelSleep,
    onTogglePlayPause = { actions.setPlaying(!state.showsPause()) },
    onSeekTo = rememberSeekAsks(actions::seekTo),
    onSeekBackward = actions::seekBackward,
    onSeekForward = actions::seekForward,
    onSetSpeed = actions::setSpeed,
    onSetSubtitleLanguage = actions::setSubtitleLanguage,
    onMore = onMore,
    toggles = toggles,
    queue = queue,
    lock = lock,
)

class PhoneSleep(val start: (Duration) -> Unit, val stopAfterItem: () -> Unit, val cancel: () -> Unit)

@Suppress("TooManyFunctions")
class PhonePlayerActions(
    private val controller: PlaybackController,
    private val skip: (SkipDirection) -> Unit,
    private val repeat: (RepeatMode) -> Unit,
    private val sleep: PhoneSleep,
) : PlayerActions {
    override fun togglePlayPause() = controller.togglePlayPause()

    override fun setPlaying(wanted: Boolean) = controller.setPlaying(wanted)

    override fun seekTo(positionMs: Long) = controller.seekTo(positionMs)

    override fun seekBackward() = controller.seekBackward()

    override fun seekForward() = controller.seekForward()

    override fun skipPrevious() = skip(SkipDirection.PREVIOUS)

    override fun skipNext() = skip(SkipDirection.NEXT)

    override fun setSpeed(speed: Float) = controller.setSpeed(speed)

    override fun setSubtitleLanguage(languageCode: String?) = controller.setSubtitleLanguage(languageCode)

    override fun setSkipSilence(enabled: Boolean) = controller.setSkipSilence(enabled)

    override fun setVolumeBoost(boost: VolumeBoost) = controller.setVolumeBoost(boost)

    override fun setRepeatMode(mode: RepeatMode) = repeat(mode)

    override fun startSleep(duration: Duration) = sleep.start(duration)

    override fun stopSleepAfterItem() = sleep.stopAfterItem()

    override fun cancelSleep() = sleep.cancel()
}

@Suppress("TooManyFunctions")
class TargetPlayerActions(
    private val id: String,
    private val latest: () -> TargetState,
    private val deck: TargetDeck,
    private val switchOffWhenSleepEnds: Boolean = false,
) : PlayerActions {
    private fun send(control: TargetControl) = deck.act(id, control)

    override fun togglePlayPause() {
        val playing = latest().playing
        send(TargetControl(if (playing) TargetAction.PAUSE else TargetAction.PLAY))
    }

    override fun setPlaying(wanted: Boolean) {
        send(TargetControl(if (wanted) TargetAction.PLAY else TargetAction.PAUSE))
    }

    override fun seekTo(positionMs: Long) = send(TargetControl(TargetAction.SEEK, positionMs = positionMs))

    override fun seekBackward() = seekBy(-SeekSteps.BACK_MS)

    override fun seekForward() = seekBy(SeekSteps.FORWARD_MS)

    private fun seekBy(deltaMs: Long) {
        val now = latest()
        val top = now.shownLengthMs ?: Long.MAX_VALUE
        send(TargetControl(TargetAction.SEEK, positionMs = (now.positionMs + deltaMs).coerceIn(0, top)))
    }

    override fun skipPrevious() = send(TargetControl(TargetAction.PREVIOUS))

    override fun skipNext() = send(TargetControl(TargetAction.NEXT))

    override fun setSpeed(speed: Float) {
        Diag.log("targets", "dewidebug $id: speed $speed asked on the player but a target has no speed action; ignored")
    }

    override fun setSubtitleLanguage(languageCode: String?) = send(
        TargetControl(
            TargetAction.CAPTIONS,
            captions = CaptionsAsk(on = languageCode != null, language = languageCode)
        ),
    )

    override fun setSkipSilence(enabled: Boolean) =
        send(TargetControl(TargetAction.SOUND, sound = latest().sound.copy(skipSilence = enabled)))

    override fun setVolumeBoost(boost: VolumeBoost) =
        send(TargetControl(TargetAction.SOUND, sound = latest().sound.copy(boost = boost)))

    fun setAudioOnly(audioOnly: Boolean) {
        Diag.log("targets", "dewidebug $id: audioOnly -> $audioOnly")
        send(TargetControl(TargetAction.SOUND, sound = latest().sound.copy(audioOnly = audioOnly)))
    }

    override fun setRepeatMode(mode: RepeatMode) = send(TargetControl(TargetAction.REPEAT, repeat = mode))

    override fun startSleep(duration: Duration) = deck.startSleep(id, duration, switchOffWhenSleepEnds)

    override fun stopSleepAfterItem() {
        latest().current?.item?.itemId?.let { current ->
            deck.sleepAfterItems(id, listOf(current), null, switchOffWhenSleepEnds)
        }
    }

    override fun cancelSleep() = deck.cancelSleep(id)
}
