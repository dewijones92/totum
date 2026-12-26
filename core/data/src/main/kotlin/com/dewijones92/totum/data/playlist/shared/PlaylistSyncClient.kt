package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

public class PlaylistSyncClient(client: OkHttpClient, private val base: String, token: () -> String) : PlaylistSyncApi {
    private val pi = HomePiCall(client, token, "playlists")

    override suspend fun sync(ask: PlaylistAsk): HomeAnswer<PlaylistNews> {
        val body = SharedPlaylistJson.encodeToString(PlaylistAsk.serializer(), ask).toRequestBody(JSON)
        val what = "POST $PATH (${ask.changes.size} change(s))"
        return pi.call(what, { Request.Builder().url("$base$PATH").post(body) }) {
            SharedPlaylistJson.decodeFromString(PlaylistNews.serializer(), it)
        }
    }

    public companion object {
        public const val PATH: String = "/playlists/sync"
        private val JSON = "application/json".toMediaType()
    }
}
