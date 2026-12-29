package com.dewijones92.totum.reminders.kit

import androidx.compose.runtime.Composable

@Composable
fun KeepScreenAwake(where: String) {
    HoldScreen(
        keepOn = true,
        tag = "reminders",
        entered = "$where keeps the screen awake",
        left = "$where left; the screen may sleep again",
    )
}
