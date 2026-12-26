package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Reason

/**
 * An item that has a picture and goes out as sound. Whoever chose the sound says it: the code that sends sees only
 * sound, and cannot know that there is a picture, or why it stays away.
 */
public data class OnlySound(public val itemId: String, public val reason: Reason)
