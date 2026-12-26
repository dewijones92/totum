package com.dewijones92.totum.ownvoice

import com.dewijones92.totum.kids.Clip

enum class WhyStopped { NOT_ALLOWED, NO_MICROPHONE, NOTHING_HEARD, SOUND_TAKEN, ALARM, LOCKED, LEFT, NOT_SAVED }

sealed interface OwnVoiceStep {
    data object Idle : OwnVoiceStep
    data class Recording(val clip: Clip) : OwnVoiceStep
    data class Waiting(val clip: Clip, val alsoAskedFor: Clip? = null) : OwnVoiceStep
    data class Stopped(val clip: Clip, val why: WhyStopped) : OwnVoiceStep
}
