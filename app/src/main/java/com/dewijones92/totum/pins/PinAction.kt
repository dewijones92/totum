package com.dewijones92.totum.pins

import androidx.annotation.StringRes
import com.dewijones92.totum.R

enum class PinAction(@param:StringRes val label: Int) {
    PLAY(R.string.pin_menu_play),
    SHUFFLE(R.string.pin_menu_shuffle),
    PLAY_NEXT(R.string.queue_play_next),
    ADD_TO_QUEUE(R.string.queue_add),
    START_RADIO(R.string.pin_menu_radio),
    START_DISCOVER(R.string.pin_menu_discover),
    GO_TO_ALBUM(R.string.pin_menu_go_album),
    GO_TO_ARTIST(R.string.pin_menu_go_artist),
    GO_TO_PLAYLIST(R.string.pin_menu_go_playlist),
    GO_TO_SOURCE(R.string.pin_menu_go_source),
    GO_TO_SEED(R.string.pin_menu_seed),
    SAVE_ALBUM(R.string.pin_menu_save),
    FOLLOW_ARTIST(R.string.pin_menu_follow),
    SHUFFLE_SONGS(R.string.pin_menu_shuffle_songs),
    ARTIST_RADIO(R.string.pin_menu_artist_radio),
    RESTART_RADIO(R.string.pin_menu_restart_radio),
    RESTART_DISCOVER(R.string.pin_menu_restart_discover),
    SHUFFLE_AGAIN(R.string.pin_menu_shuffle_again),
    TOGGLE_PIN(R.string.pin_pin),
    REARRANGE(R.string.pin_rearrange),
    ADD_TO_HOME(R.string.pin_home),
    ADD_TO_HOME_LOCKED(R.string.pin_home_locked),
    REMOVE_FROM_RECENT(R.string.pin_menu_forget),
}

val Pin.playsARun: Boolean
    get() = this is Pin.Album || this is Pin.Playlist || this is Pin.ShuffleAllOf || this is Pin.ArtistSongs ||
        this is Pin.Radio || this is Pin.Discover || this is Pin.Artist

fun PinAction.asksWhereItGoes(pin: Pin): Boolean = when (this) {
    PinAction.PLAY, PinAction.SHUFFLE, PinAction.SHUFFLE_AGAIN -> pin.playsARun
    PinAction.SHUFFLE_SONGS -> pin is Pin.Artist
    PinAction.START_RADIO, PinAction.START_DISCOVER, PinAction.ARTIST_RADIO,
    PinAction.RESTART_RADIO, PinAction.RESTART_DISCOVER -> true
    else -> false
}

fun pinMenuFor(pin: Pin, inRecent: Boolean, canRearrange: Boolean = false): List<PinAction> {
    val own = when (pin) {
        is Pin.Item -> emptyList()
        is Pin.Album -> listOf(
            PinAction.PLAY,
            PinAction.SHUFFLE,
            PinAction.PLAY_NEXT,
            PinAction.ADD_TO_QUEUE,
            PinAction.START_RADIO,
            PinAction.START_DISCOVER,
            PinAction.GO_TO_ALBUM,
            PinAction.GO_TO_ARTIST,
            PinAction.SAVE_ALBUM,
        )
        is Pin.Playlist -> listOf(
            PinAction.PLAY,
            PinAction.SHUFFLE,
            PinAction.PLAY_NEXT,
            PinAction.ADD_TO_QUEUE,
            PinAction.GO_TO_PLAYLIST,
        )
        is Pin.Artist -> listOfNotNull(
            PinAction.SHUFFLE_SONGS.takeIf { pin.browseId != null },
            PinAction.ARTIST_RADIO.takeIf { pin.radioPlaylistId != null },
            PinAction.START_DISCOVER.takeIf { pin.browseId != null },
            PinAction.GO_TO_ARTIST,
            PinAction.FOLLOW_ARTIST.takeIf { pin.browseId != null },
        )
        is Pin.Radio -> listOfNotNull(
            PinAction.RESTART_RADIO,
            PinAction.START_DISCOVER.takeIf { pin.videoId != null },
            PinAction.GO_TO_SEED.takeIf { pin.videoId != null },
        )
        is Pin.Discover -> listOf(PinAction.RESTART_DISCOVER, PinAction.GO_TO_ARTIST)
        is Pin.Show -> listOf(PinAction.PLAY, PinAction.GO_TO_SOURCE)
        is Pin.ShuffleAllOf -> listOfNotNull(
            PinAction.SHUFFLE_AGAIN,
            PinAction.GO_TO_SOURCE.takeIf { pin.sources.size == 1 },
        )
        is Pin.ArtistSongs -> listOfNotNull(
            PinAction.SHUFFLE_AGAIN,
            PinAction.START_DISCOVER.takeIf { pin.artistId != null },
            PinAction.GO_TO_ARTIST,
        )
    }
    val replayable = pin !is Pin.Artist || pin.browseId != null || pin.radioPlaylistId != null
    val common = listOfNotNull(
        PinAction.TOGGLE_PIN.takeIf { replayable },
        PinAction.REARRANGE.takeIf { canRearrange },
        PinAction.ADD_TO_HOME.takeIf { replayable },
        PinAction.ADD_TO_HOME_LOCKED.takeIf { replayable && pin.mayShowPicture },
        PinAction.REMOVE_FROM_RECENT.takeIf { inRecent },
    )
    return own + common
}
