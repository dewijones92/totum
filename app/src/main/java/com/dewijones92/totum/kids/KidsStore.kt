package com.dewijones92.totum.kids

import android.content.Context
import com.dewijones92.totum.reminders.kit.JsonPrefs

interface KidsStore {
    fun read(): KidsSettings
    fun write(settings: KidsSettings)
}

class InMemoryKidsStore(private var settings: KidsSettings = KidsSettings()) : KidsStore {
    override fun read(): KidsSettings = settings

    override fun write(settings: KidsSettings) {
        this.settings = settings
    }
}

class SharedPrefsKidsStore(context: Context) : KidsStore {
    private val prefs = JsonPrefs(context.applicationContext, "totum_kids_corner", KidsCorner.TAG)

    override fun read(): KidsSettings = prefs.read(KEY, KidsSettings(), KidsSettings::decode)

    override fun write(settings: KidsSettings) = prefs.write(KEY, KidsSettings.encode(settings))

    private companion object {
        const val KEY = "settings"
    }
}
