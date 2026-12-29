package com.dewijones92.totum.reminders.kit

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.dewijones92.totum.common.Diag

interface SoundRoom {
    fun take()

    fun giveBack()

    object Taken : SoundRoom {
        override fun take() = Unit

        override fun giveBack() = Unit
    }
}

class AlarmFocus(context: Context, private val tag: String) : SoundRoom {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var focus: AudioFocusRequest? = null

    override fun take() {
        if (focus != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(alarmSpeech)
            .build()
        Diag.log(tag, "dewidebug voice focus=${audio.requestAudioFocus(request)}")
        focus = request
    }

    override fun giveBack() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }
}

internal val alarmSpeech: AudioAttributes by lazy {
    AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
}
