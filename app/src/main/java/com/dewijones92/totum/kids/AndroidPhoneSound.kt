package com.dewijones92.totum.kids

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager

class AndroidPhoneSound(
    context: Context,
    private val gain: Int = AudioManager.AUDIOFOCUS_GAIN,
) : PhoneSound {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var held: AudioFocusRequest? = null

    override fun ask(changed: (SoundChange) -> Unit): Boolean {
        giveBack()
        val request = AudioFocusRequest.Builder(gain)
            .setAudioAttributes(AssetKidsVoice.SPOKEN)
            .setWillPauseWhenDucked(gain != AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener { change -> meaningOf(change)?.let(changed) }
            .build()
        val granted = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) held = request
        return granted
    }

    override fun giveBack() {
        held?.let(audio::abandonAudioFocusRequest)
        held = null
    }

    private fun meaningOf(change: Int): SoundChange? = when (change) {
        AudioManager.AUDIOFOCUS_GAIN -> SoundChange.OURS_AGAIN
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> SoundChange.SPOKEN_OVER
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> SoundChange.LOST_FOR_A_WHILE
        AudioManager.AUDIOFOCUS_LOSS -> SoundChange.LOST
        else -> null
    }
}
