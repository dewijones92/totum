package com.dewijones92.totum.clock

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.IconCompat
import com.dewijones92.totum.pins.HomeScreenDoor
import com.dewijones92.totum.pins.emojiPicture
import com.dewijones92.totum.theme.ClockDial

internal fun Context.doorOf(timer: ReadyTimer): HomeScreenDoor = HomeScreenDoor(
    key = "timer-${timer.id}",
    label = resources.title(timer.face, timer.lengthMs),
    icon = IconCompat.createWithAdaptiveBitmap(emojiPicture(timer.face.emoji, ClockDial.toArgb())),
    intent = ClockActivity.intent(this, BigOf.Ready(timer.id)),
)
