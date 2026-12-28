package com.dewijones92.totum.karaoke

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.KaraokeIds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * What the owner chose. [address] is private: it is never logged, never in a backup, and taken out of every report.
 * A report leaves out as well: [onceSeen], earlier addresses and the ids of every song read so far, and [names], their
 * titles and credits, which can be ordinary words. The queue, the history and the log can name them long after the page
 * is gone, so both only ever grow.
 */
data class KaraokeSettings(
    val address: String = "",
    val singer: Singer = Singer.ON,
    val onceSeen: Set<String> = emptySet(),
    val names: Set<String> = emptySet(),
) {
    val isOn: Boolean get() = KaraokeAddress.parse(address) != null
    val secrets: List<String> get() = (KaraokeAddress.secretsIn(address) + onceSeen).distinct()
}

private fun KaraokeSettings.movedTo(typed: String) =
    copy(address = typed.trim(), onceSeen = onceSeen + KaraokeAddress.secretsIn(address))

/** A name that the first versions kept among the ids, and that could be an address, is known as a name from here on. */
private fun KaraokeSettings.havingSeen(ids: Set<String>, names: Set<String>) =
    copy(onceSeen = onceSeen - names + ids, names = this.names + names)

interface KaraokeChoices {
    val settings: StateFlow<KaraokeSettings>
    fun setAddress(address: String)
    fun setSinger(singer: Singer)

    /** Adds the [ids] and [names] of songs to what no report may hold. */
    fun remember(ids: Set<String>, names: Set<String>)
}

/** Its own file, which no backup reads. */
class PrefsKaraokeChoices(context: Context, name: String = "totum_karaoke") : KaraokeChoices {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    override val settings: StateFlow<KaraokeSettings> = _settings.asStateFlow()

    /**
     * The first versions kept the names in [ONCE_SEEN] too. What can be an id or an address stays there
     * until the page says that it is a name.
     */
    private fun read(): KaraokeSettings {
        val (known, olderNames) = prefs.getStringSet(ONCE_SEEN, null).orEmpty()
            .partition { said -> KaraokeIds.isOne(said) || said.any { it in IN_AN_ADDRESS } }
        return KaraokeSettings(
            address = prefs.getString(ADDRESS, "").orEmpty(),
            singer = if (prefs.getBoolean(SINGER, true)) Singer.ON else Singer.OFF,
            onceSeen = known.toSet(),
            names = prefs.getStringSet(NAMES, null).orEmpty() + olderNames,
        )
    }

    override fun setAddress(address: String) {
        val now = _settings.updateAndGet { it.movedTo(address) }
        prefs.edit {
            putString(ADDRESS, now.address)
            putNames(now)
        }
        Diag.log("karaoke", "dewidebug the page's address is ${if (now.address.isEmpty()) "taken away" else "set"}")
    }

    override fun setSinger(singer: Singer) {
        prefs.edit { putBoolean(SINGER, singer == Singer.ON) }
        _settings.update { it.copy(singer = singer) }
    }

    override fun remember(ids: Set<String>, names: Set<String>) {
        val before = settings.value
        if (before.havingSeen(ids, names) == before) return
        val now = _settings.updateAndGet { it.havingSeen(ids, names) }
        prefs.edit { putNames(now) }
    }

    private fun SharedPreferences.Editor.putNames(now: KaraokeSettings) {
        putStringSet(ONCE_SEEN, now.onceSeen)
        putStringSet(NAMES, now.names)
    }

    private companion object {
        const val ADDRESS = "address"
        const val SINGER = "with_singer"
        const val ONCE_SEEN = "once_seen"
        const val NAMES = "names_once_seen"
        const val IN_AN_ADDRESS = "/.:"
    }
}

class InMemoryKaraokeChoices(start: KaraokeSettings = KaraokeSettings()) : KaraokeChoices {
    private val _settings = MutableStateFlow(start)
    override val settings: StateFlow<KaraokeSettings> = _settings.asStateFlow()
    override fun setAddress(address: String) = _settings.update { it.movedTo(address) }
    override fun setSinger(singer: Singer) = _settings.update { it.copy(singer = singer) }
    override fun remember(ids: Set<String>, names: Set<String>) = _settings.update { it.havingSeen(ids, names) }
}
