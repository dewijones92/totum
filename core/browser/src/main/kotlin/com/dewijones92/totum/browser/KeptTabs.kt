package com.dewijones92.totum.browser

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

public object KeptTabs {
    @Serializable
    private data class Kept(val address: String, val title: String = "", val chosen: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true }

    public fun write(tabs: Tabs): String = json.encodeToString(
        tabs.of(TabKind.ORDINARY).mapNotNull { tab ->
            tab.address?.let { Kept(it.whole, tab.title, tab.id == tabs.chosen) }
        },
    )

    public fun read(text: String?): Tabs {
        val kept = try {
            json.decodeFromString<List<Kept>>(text ?: return Tabs())
        } catch (_: SerializationException) {
            return Tabs()
        }
        val tabs = kept.fold(Tabs()) { tabs, one ->
            PageAddress.read(one.address)?.let { tabs.opened(TabKind.ORDINARY, it, one.title) } ?: tabs
        }
        val front = kept.firstOrNull { it.chosen }?.address
        return tabs.all.firstOrNull { it.address?.whole == front }?.let { tabs.chosen(it.id) } ?: tabs
    }
}
