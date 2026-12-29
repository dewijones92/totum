package com.dewijones92.totum.clock

import android.content.Context
import com.dewijones92.totum.reminders.kit.JsonPrefs

class SharedPrefsClockStore(context: Context) : ClockStore {
    private val prefs = JsonPrefs(context, "totum_clock", ClockController.TAG)

    override fun load(): ClockMemory = prefs.read(KEY, ClockMemory(), ClockCodec::decode)

    override fun save(memory: ClockMemory) = prefs.write(KEY, ClockCodec.encode(memory))

    private companion object {
        const val KEY = "memory"
    }
}
