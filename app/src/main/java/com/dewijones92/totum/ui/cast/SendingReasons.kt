package com.dewijones92.totum.ui.cast

import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay

/** Each takes the device's name. */
@StringRes
@Suppress("CyclomaticComplexMethod")
internal fun Reason.wording(): Int = when (this) {
    Reason.CANNOT_PLAY_THIS_FORMAT -> R.string.sending_why_format
    Reason.CANNOT_PLAY_THIS_SIZE -> R.string.sending_why_size
    Reason.PLAYS_SOUND_ONLY -> R.string.sending_why_no_picture
    Reason.THIS_WAY_CANNOT_CARRY_IT -> R.string.sending_why_carry
    Reason.CANNOT_BE_READ -> R.string.sending_why_unreadable
    Reason.FILE_IS_GONE -> R.string.sending_why_gone
    Reason.BOOST_IS_ON -> R.string.sending_why_boost
    Reason.SILENCE_SKIPPING_IS_ON -> R.string.sending_why_silence
    Reason.ONLY_SOUND_WAS_ASKED_FOR -> R.string.sending_why_sound_asked
    Reason.ON_MOBILE_DATA -> R.string.sending_why_mobile_data
    Reason.PICTURE_COULD_NOT_BE_LOADED -> R.string.sending_why_picture_not_loaded
    Reason.ONLY_THE_SOUND_IS_SAVED -> R.string.sending_why_only_sound_saved
    Reason.CAPTIONS_ARE_BEING_SAVED -> R.string.sending_why_captions_being_saved
    Reason.THE_ORIGINAL_IS_SENT -> R.string.sending_why_original
    Reason.NOT_FOUND -> R.string.sending_why_not_found
    Reason.DID_NOT_CONNECT -> R.string.sending_why_no_connection
    Reason.NO_ANSWER -> R.string.sending_why_no_answer
    Reason.REFUSED -> R.string.sending_why_refused
    Reason.DID_NOT_FETCH_IT -> R.string.sending_why_not_fetched
    Reason.TOO_SLOW -> R.string.sending_why_slow
    Reason.LOST -> R.string.sending_why_lost
    Reason.NO_ADDRESS -> R.string.sending_why_no_address
    Reason.VPN_IN_THE_WAY -> R.string.sending_why_vpn
    Reason.SOURCE_NOT_REACHED -> R.string.sending_why_source
    Reason.ADDRESS_RAN_OUT -> R.string.sending_why_ran_out
    Reason.SOUND_CANNOT_BE_DECODED -> R.string.sending_why_sound_format
    Reason.DID_NOT_START -> R.string.sending_why_not_started
    Reason.STOPPED_WITH_AN_ERROR -> R.string.sending_why_error
    Reason.NEARLY_EVERY_DEVICE_PLAYS_IT -> R.string.sending_why_nearly_every
    Reason.OFTEN_STAYS_SILENT -> R.string.sending_why_often_silent
    Reason.OFTEN_STAYS_BLACK -> R.string.sending_why_often_black
    Reason.CHOSEN_BY_YOU -> R.string.sending_why_chosen
    Reason.EVERY_WAY_WAS_REFUSED -> R.string.sending_why_every_way
    Reason.UNKNOWN -> R.string.sending_why_unknown
}

/** What a person can do about it. Null where there is nothing, or where nothing is wrong. */
@StringRes
@Suppress("CyclomaticComplexMethod")
internal fun Reason.advice(): Int? = when (this) {
    Reason.CANNOT_PLAY_THIS_FORMAT, Reason.CANNOT_BE_READ -> R.string.sending_try_another_copy
    Reason.FILE_IS_GONE -> R.string.sending_try_download_again
    Reason.CANNOT_PLAY_THIS_SIZE -> R.string.sending_try_lower_picture
    Reason.THIS_WAY_CANNOT_CARRY_IT, Reason.EVERY_WAY_WAS_REFUSED -> R.string.sending_try_another_way
    Reason.ONLY_SOUND_WAS_ASKED_FOR -> R.string.sending_try_watch
    Reason.ON_MOBILE_DATA -> R.string.sending_try_wifi
    Reason.PICTURE_COULD_NOT_BE_LOADED -> R.string.sending_try_watch_again
    Reason.NOT_FOUND, Reason.DID_NOT_CONNECT, Reason.NO_ANSWER -> R.string.sending_try_it_is_on
    Reason.REFUSED -> R.string.sending_try_look_at_it
    Reason.DID_NOT_FETCH_IT -> R.string.sending_try_same_wifi
    Reason.TOO_SLOW -> R.string.sending_try_nearer
    Reason.LOST -> R.string.sending_try_connect_again
    Reason.NO_ADDRESS -> R.string.sending_try_join_wifi
    Reason.VPN_IN_THE_WAY -> R.string.sending_try_vpn_off
    Reason.SOURCE_NOT_REACHED, Reason.ONLY_THE_SOUND_IS_SAVED -> R.string.sending_try_internet
    Reason.SOUND_CANNOT_BE_DECODED -> R.string.sending_try_other_sound
    Reason.DID_NOT_START, Reason.STOPPED_WITH_AN_ERROR -> R.string.sending_try_again
    Reason.ADDRESS_RAN_OUT -> R.string.sending_try_play_again
    Reason.CAPTIONS_ARE_BEING_SAVED -> R.string.sending_try_in_a_minute
    Reason.BOOST_IS_ON,
    Reason.SILENCE_SKIPPING_IS_ON,
    Reason.THE_ORIGINAL_IS_SENT,
    Reason.NEARLY_EVERY_DEVICE_PLAYS_IT,
    Reason.OFTEN_STAYS_SILENT,
    Reason.OFTEN_STAYS_BLACK,
    Reason.CHOSEN_BY_YOU,
    Reason.PLAYS_SOUND_ONLY,
    Reason.UNKNOWN,
    -> null
}

@StringRes
internal fun SendWay.wording(): Int = when (this) {
    SendWay.CHROMECAST -> R.string.sending_way_chromecast
    SendWay.DLNA -> R.string.sending_way_dlna
    SendWay.AIRPLAY -> R.string.sending_way_airplay
    SendWay.KODI -> R.string.sending_way_kodi
    SendWay.TOTUM_TV -> R.string.sending_way_totum_tv
    SendWay.BROWSER -> R.string.sending_way_browser
    SendWay.JELLYFIN -> R.string.sending_way_jellyfin
    SendWay.SPEAKER -> R.string.sending_way_speaker
    SendWay.UNKNOWN -> R.string.sending_way_unknown
}

@StringRes
internal fun Extra.wording(): Int = when (this) {
    Extra.BOOST -> R.string.sending_extra_boost
    Extra.SILENCE_SKIPPING -> R.string.sending_extra_silence
    Extra.SPEED -> R.string.sending_extra_speed
    Extra.SEGMENT_SKIPS -> R.string.sending_extra_segments
    Extra.CAPTIONS -> R.string.sending_extra_captions
    Extra.UNKNOWN -> R.string.sending_extra_unknown
}
