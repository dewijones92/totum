package com.dewijones92.totum.karaoke

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * What the owner chose. [address] is private: it is never logged, never in a backup, and taken out of every report.
 * [onceSeen] is what a report must leave out as well: earlier addresses, and the ids, titles and credits of every song
 * read so far. The queue, the history and the log can name them long after the page is gone, so it only ever grows.
 */
data class KaraokeSettings(
    val address: String = "",
    val singer: Singer = Singer.ON,
    val onceSeen: Set<String> = emptySet(),
) {
    val isOn: Boolean get() = KaraokeAddress.parse(address) != null
    val secrets: List<String> get() = (KaraokeAddress.secretsIn(address) + onceSeen).distinct()
}

private fun KaraokeSettings.movedTo(typed: String) =
    copy(address = typed.trim(), onceSeen = onceSeen + KaraokeAddress.secretsIn(address))

interface KaraokeChoices {
    val settings: StateFlow<KaraokeSettings>
    fun setAddress(address: String)
    fun setSinger(singer: Singer)

    /** Adds [names] to what no report may hold. */
    fun remember(names: Set<String>)
}

/** Its own file, which no backup reads. */
class PrefsKaraokeChoices(context: Context, name: String = "totum_karaoke") : KaraokeChoices {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(
        KaraokeSettings(
            address = prefs.getString(ADDRESS, "").orEmpty(),
            singer = if (prefs.getBoolean(SINGER, true)) Singer.ON else Singer.OFF,
            onceSeen = prefs.getStringSet(ONCE_SEEN, null).orEmpty().toSet(),
        ),
    )
    override val settings: StateFlow<KaraokeSettings> = _settings.asStateFlow()

    override fun setAddress(address: String) {
        val now = _settings.updateAndGet { it.movedTo(address) }
        prefs.edit {
            putString(ADDRESS, now.address)
            putStringSet(ONCE_SEEN, now.onceSeen)
        }
        Diag.log("karaoke", "dewidebug the page's address is ${if (now.address.isEmpty()) "taken away" else "set"}")
    }

    override fun setSinger(singer: Singer) {
        prefs.edit { putBoolean(SINGER, singer == Singer.ON) }
        _settings.update { it.copy(singer = singer) }
    }

    override fun remember(names: Set<String>) {
        if (settings.value.onceSeen.containsAll(names)) return
        val now = _settings.updateAndGet { it.copy(onceSeen = it.onceSeen + names) }
        prefs.edit { putStringSet(ONCE_SEEN, now.onceSeen) }
    }

    private companion object {
        const val ADDRESS = "address"
        const val SINGER = "with_singer"
        const val ONCE_SEEN = "once_seen"
    }
}

class InMemoryKaraokeChoices(start: KaraokeSettings = KaraokeSettings()) : KaraokeChoices {
    private val _settings = MutableStateFlow(start)
    override val settings: StateFlow<KaraokeSettings> = _settings.asStateFlow()
    override fun setAddress(address: String) = _settings.update { it.movedTo(address) }
    override fun setSinger(singer: Singer) = _settings.update { it.copy(singer = singer) }
    override fun remember(names: Set<String>) = _settings.update { it.copy(onceSeen = it.onceSeen + names) }
}
