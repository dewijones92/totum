package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.TargetControl
import kotlin.time.Duration

interface TargetDeck {
    fun act(id: String, control: TargetControl)

    fun startSleep(id: String, duration: Duration, switchOff: Boolean = false)

    fun sleepAfterItems(id: String, itemIds: List<String>, title: String?, switchOff: Boolean = false)

    fun cancelSleep(id: String)
}
