package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isKaraoke
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.settings.listeningIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SoundWhy {
    PICTURE_GIVEN_UP,

    /** No decoder on this phone shows it. A TV may, so it counts on the phone only. */
    PICTURE_NOT_SHOWN_HERE,

    /** It was asked for when the device changed, and did not come, so the sound went on. */
    PICTURE_NOT_LOADED,
    MUSIC_ON_THE_PHONE,
    LISTEN_MODE,
    MOBILE_DATA,
    NO_SCREEN_THERE,
    LISTEN_PRESSED_THERE,
    LISTEN_PRESSED_FOR_THIS_SONG,
    ONLY_THE_SOUND_IS_SAVED,
}

enum class PictureWhy { WATCHING, SCREEN_THERE, ASKED_FOR, THE_WORDS_ARE_IN_IT }

sealed interface SoundOrPicture {
    data class Sound(val why: SoundWhy) : SoundOrPicture
    data class Picture(val why: PictureWhy) : SoundOrPicture
}

val SoundOrPicture.isSound: Boolean get() = this is SoundOrPicture.Sound

internal val SoundOrPicture.isOfTheItemItself: Boolean
    get() = this is SoundOrPicture.Sound && why in OF_THE_ITEM_ITSELF

private val OF_THE_ITEM_ITSELF =
    setOf(SoundWhy.PICTURE_GIVEN_UP, SoundWhy.PICTURE_NOT_SHOWN_HERE, SoundWhy.MUSIC_ON_THE_PHONE)

class PictureRule(
    private val mode: () -> PlaybackMode,
    private val metered: () -> Boolean = { false },
    private val playsOn: () -> PlaysOn? = { null },
) {
    private val choices = PictureChoices()

    private val _listenOn = MutableStateFlow<String?>(null)
    val listenOnDevice: StateFlow<String?> = _listenOn.asStateFlow()

    fun of(item: MediaItem, overTheNetwork: Boolean = true): SoundOrPicture {
        val there = playsOn()
        return when {
            choices.gaveUp(item.id) -> SoundOrPicture.Sound(SoundWhy.PICTURE_GIVEN_UP)
            there == null -> onThePhone(item)
            !there.showsPictures -> SoundOrPicture.Sound(SoundWhy.NO_SCREEN_THERE)
            else -> onAScreen(there, item.id, overTheNetwork)
        }
    }

    fun listening(playing: MediaItemId? = null): Boolean {
        val there = playsOn()?.takeIf { it.showsPictures } ?: return listeningIn(mode(), metered())
        return onAScreen(there, playing, overTheNetwork = true).isSound
    }

    private fun onThePhone(item: MediaItem): SoundOrPicture = when {
        choices.isNotShownHere(item.id) -> SoundOrPicture.Sound(SoundWhy.PICTURE_NOT_SHOWN_HERE)
        item.isKaraoke -> karaokeOnThePhone(item.id)
        item.contentKind == MediaContentKind.MUSIC && !choices.wasAskedFor(item.id) ->
            SoundOrPicture.Sound(SoundWhy.MUSIC_ON_THE_PHONE)
        !listeningIn(mode(), metered()) -> SoundOrPicture.Picture(PictureWhy.WATCHING)
        mode() == PlaybackMode.AUDIO -> SoundOrPicture.Sound(SoundWhy.LISTEN_MODE)
        else -> SoundOrPicture.Sound(SoundWhy.MOBILE_DATA)
    }

    /** The phone's own mode does not decide here: without its picture a karaoke song has no words. */
    private fun karaokeOnThePhone(id: MediaItemId): SoundOrPicture = when {
        choices.isListenedTo(id) -> SoundOrPicture.Sound(SoundWhy.LISTEN_PRESSED_FOR_THIS_SONG)
        choices.wasAskedFor(id) -> SoundOrPicture.Picture(PictureWhy.ASKED_FOR)
        metered() && mode() != PlaybackMode.VIDEO -> SoundOrPicture.Sound(SoundWhy.MOBILE_DATA)
        else -> SoundOrPicture.Picture(PictureWhy.THE_WORDS_ARE_IN_IT)
    }

    private fun onAScreen(there: PlaysOn, id: MediaItemId?, overTheNetwork: Boolean): SoundOrPicture = when {
        _listenOn.value == there.device -> SoundOrPicture.Sound(SoundWhy.LISTEN_PRESSED_THERE)
        id != null && choices.wasAskedFor(id) -> SoundOrPicture.Picture(PictureWhy.ASKED_FOR)
        overTheNetwork && metered() && mode() != PlaybackMode.VIDEO -> SoundOrPicture.Sound(SoundWhy.MOBILE_DATA)
        else -> SoundOrPicture.Picture(PictureWhy.SCREEN_THERE)
    }

    fun choose(listen: Boolean, preferences: AppPreferences, playing: MediaItem? = null) {
        val there = playsOn()?.takeIf { it.showsPictures }
        if (there == null && playing?.isKaraoke == true) {
            choices.listenTo(playing.id, listen)
            Diag.log(TAG, "dewidebug listen=$listen counts for ${playing.id.value} only; the mode stays ${mode()}")
            return
        }
        if (there == null) {
            preferences.setPlaybackMode(if (listen) PlaybackMode.AUDIO else PlaybackMode.VIDEO)
            return
        }
        _listenOn.value = there.device.takeIf { listen }
        Diag.log(
            TAG,
            "dewidebug ${if (listen) "Listen" else "Watch"} counts on ${there.device} until it is let go; " +
                "the phone's mode stays ${mode()}",
        )
    }

    fun deviceWithoutAScreen(): PlaysOn? = playsOn()?.takeIf { !it.showsPictures }

    fun nowOn(there: PlaysOn?) {
        val was = _listenOn.value ?: return
        if (there?.device == was) return
        Diag.log(TAG, "dewidebug Listen on $was is forgotten: it now plays on ${there?.device ?: "this phone"}")
        _listenOn.value = null
    }

    fun gaveUpOn(id: MediaItemId) = choices.gaveUpOn(id)

    /** A decoder on this phone failed on the picture of [id], which is what plays. */
    fun cannotShowHere(id: MediaItemId) = choices.cannotShowHere(id)

    /** An item is started anew, so its picture is worth a try again. */
    fun startsAfresh() = choices.startsAfresh()

    fun wantsThePictureAgain(id: MediaItemId) = choices.wantsThePictureAgain(id)

    fun inputs(overTheNetwork: Boolean): String = "mode=${mode()} metered=${metered()} " +
        "on=${playsOn()?.let { "${it.device}, screen=${it.showsPictures}" } ?: "this phone"} " +
        "listenThere=${_listenOn.value != null} overTheNetwork=$overTheNetwork"

    private companion object {
        const val TAG = "playback"
    }
}

internal fun PlayableItem.comesOverTheNetwork(onDisk: LocalCopy?): Boolean = when (val from = handle) {
    is PlayHandle.LocalVideo -> false
    is PlayHandle.Podcast -> from.localPath == null && onDisk?.audioOnly != false
    is PlayHandle.Video, is PlayHandle.External, is PlayHandle.Karaoke -> onDisk?.audioOnly != false
}
