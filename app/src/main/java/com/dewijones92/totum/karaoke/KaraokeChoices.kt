package com.dewijones92.totum.karaoke

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the owner chose. [address] is private: it is never logged, never in a backup, and taken out of every report.
 * [names] are the ids and titles of the songs read last, so that a report can leave those out too.
 */
data class KaraokeSettings(
    val address: String = "",
    val singer: Singer = Singer.ON,
    val names: Set<String> = emptySet(),
) {
    val isOn: Boolean get() = KaraokeAddress.parse(address) != null
    val secrets: List<String> get() = KaraokeAddress.secretsIn(address) + names
}

interface KaraokeChoices {
    val settings: StateFlow<KaraokeSettings>
    fun setAddress(address: String)
    fun setSinger(singer: Singer)
    fun remember(names: Set<String>)
}

/** Its own file, which no backup reads. */
class PrefsKaraokeChoices(context: Context, name: String = "totum_karaoke") : KaraokeChoices {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(
        KaraokeSettings(
            address = prefs.getString(ADDRESS, "").orEmpty(),
            singer = if (prefs.getBoolean(SINGER, true)) Singer.ON else Singer.OFF,
            names = prefs.getStringSet(NAMES, null).orEmpty().toSet(),
        ),
    )
    override val settings: StateFlow<KaraokeSettings> = _settings.asStateFlow()

    override fun setAddress(address: String) {
        val typed = address.trim()
        prefs.edit { putString(ADDRESS, typed) }
        _settings.update { it.copy(address = typed) }
        Diag.log("karaoke", "dewidebug the page's address is ${if (typed.isEmpty()) "taken away" else "set"}")
    }

    override fun setSinger(singer: Singer) {
        prefs.edit { putBoolean(SINGER, singer == Singer.ON) }
        _settings.update { it.copy(singer = singer) }
    }

    override fun remember(names: Set<String>) {
        if (names == settings.value.names) return
        prefs.edit { putStringSet(NAMES, names) }
        _settings.update { it.copy(names = names) }
    }

    private companion object {
        const val ADDRESS = "address"
        const val SINGER = "with_singer"
        const val NAMES = "names"
    }
}

class InMemoryKaraokeChoices(start: KaraokeSettings = KaraokeSettings()) : KaraokeChoices {
    private val _settings = MutableStateFlow(start)
    override val settings: StateFlow<KaraokeSettings> = _settings.asStateFlow()
    override fun setAddress(address: String) = _settings.update { it.copy(address = address.trim()) }
    override fun setSinger(singer: Singer) = _settings.update { it.copy(singer = singer) }
    override fun remember(names: Set<String>) = _settings.update { it.copy(names = names) }
}
