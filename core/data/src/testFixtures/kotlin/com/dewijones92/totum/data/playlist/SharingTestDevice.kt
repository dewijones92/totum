package com.dewijones92.totum.data.playlist

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.playlist.fake.InMemoryPlaylistNotes
import com.dewijones92.totum.data.playlist.shared.OwnPlaylists
import com.dewijones92.totum.data.playlist.shared.PlaylistNotes
import com.dewijones92.totum.data.playlist.shared.PlaylistSharing
import com.dewijones92.totum.data.playlist.shared.PlaylistSyncApi
import com.dewijones92.totum.data.playlist.shared.SharingDevice
import com.dewijones92.totum.data.playlist.shared.toSharedPlayable
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicInteger

/** A phone or tablet with playlists of its own that it shares through [api], without Android. */
public class SharingTestDevice(
    public val word: String,
    api: PlaylistSyncApi,
    public val clock: () -> Long = System::currentTimeMillis,
    public var keepCopy: suspend () -> Unit = {},
    own: OwnPlaylists = InMemoryLocalPlaylistStore("pl-${devices.incrementAndGet()}-"),
    public val notes: PlaylistNotes = InMemoryPlaylistNotes(),
    app: String = "1",
    read: (JsonObject) -> PlayableItem? = JsonObject::toSharedPlayable,
) {
    public val on: MutableStateFlow<Boolean> = MutableStateFlow(true)
    public var api: PlaylistSyncApi? = api

    public val sharing: PlaylistSharing = PlaylistSharing(
        own = own,
        notes = notes,
        api = { this.api },
        on = on,
        device = SharingDevice({ word }, setOf(NOT_SHARED), { this.keepCopy() }, app, read),
        clock = clock,
        pauseMs = 0,
        work = Dispatchers.Unconfined,
    )
    public val store: LocalPlaylistStore = sharing.store

    public suspend fun sync(): Unit = sharing.sync("a test")

    public suspend fun lists(): List<LocalPlaylist> = store.observePlaylists().first()

    public suspend fun list(name: String): PlaylistId = lists().single { it.name == name }.id

    public suspend fun items(id: PlaylistId): List<String> = store.observeItems(id).first().map { it.item.id.value }

    /** Every shared playlist by name, with its items in order. */
    public suspend fun shows(): Map<String, List<String>> =
        lists().filter { it.id != NOT_SHARED }.associate { it.name to items(it.id) }

    public suspend fun waiting(): Int = notes.countWaiting()

    public companion object {
        private val devices = AtomicInteger()
        public val NOT_SHARED: PlaylistId = PlaylistId("for-you")

        public fun episode(id: String): PlayableItem = PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = "Episode $id",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://feeds.example.org/${id.replace(' ', '-')}.mp3"),
            ),
            PlayHandle.Podcast(),
        )
    }
}
