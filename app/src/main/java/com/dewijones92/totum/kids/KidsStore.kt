package com.dewijones92.totum.kids

import android.content.Context
import com.dewijones92.totum.reminders.kit.JsonPrefs

interface KidsStore {
    fun read(): KidsSettings
    fun write(settings: KidsSettings)
    fun voyage(): Voyage
    fun keep(voyage: Voyage)
}

class InMemoryKidsStore(private var settings: KidsSettings = KidsSettings()) : KidsStore {
    override fun read(): KidsSettings = settings

    override fun write(settings: KidsSettings) {
        this.settings = settings
    }

    private var voyage = Voyage()

    override fun voyage(): Voyage = voyage

    override fun keep(voyage: Voyage) {
        this.voyage = voyage
    }
}

class SharedPrefsKidsStore(context: Context) : KidsStore {
    private val prefs = JsonPrefs(context.applicationContext, "totum_kids_corner", KidsCorner.TAG)
    private val onlyHere = JsonPrefs(context.applicationContext, "totum_kids_voyage", KidsCorner.TAG)

    override fun read(): KidsSettings = prefs.read(KEY, KidsSettings(), KidsSettings::decode)

    override fun write(settings: KidsSettings) = prefs.write(KEY, KidsSettings.encode(settings))

    override fun voyage(): Voyage = onlyHere.read(VOYAGE, Voyage(), Voyage::decode)

    override fun keep(voyage: Voyage) = onlyHere.write(VOYAGE, Voyage.encode(voyage))

    private companion object {
        const val KEY = "settings"
        const val VOYAGE = "voyage"
    }
}
