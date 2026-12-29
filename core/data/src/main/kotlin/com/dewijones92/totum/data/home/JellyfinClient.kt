package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinListing
import com.dewijones92.totum.data.jellyfin.JellyfinProgress
import com.dewijones92.totum.data.jellyfin.JellyfinProgressList
import com.dewijones92.totum.data.jellyfin.JellyfinVideo
import com.dewijones92.totum.data.jellyfin.imagePath
import com.dewijones92.totum.data.jellyfin.jellyfinId
import com.dewijones92.totum.data.jellyfin.streamPath
import com.dewijones92.totum.data.jellyfin.toPlayable
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

public interface JellyfinApi {
    public suspend fun browse(parent: String?, start: Int = 0): HomeAnswer<JellyfinListing>
    public suspend fun search(term: String): HomeAnswer<JellyfinListing> = HomeAnswer.No(HomePiCall.NEEDS_UPDATING)
    public fun streamUrl(item: JellyfinItem): HttpUrl
    public fun imageUrl(item: JellyfinItem): HttpUrl? = null
    public fun videoOf(id: MediaItemId): JellyfinVideo? = null
    public suspend fun progress(ids: List<String>): HomeAnswer<JellyfinProgressList> =
        HomeAnswer.No(HomePiCall.NEEDS_UPDATING)
    public suspend fun report(progress: JellyfinProgress): HomeAnswer<JellyfinProgress> =
        HomeAnswer.No(HomePiCall.NEEDS_UPDATING)
}

public fun JellyfinApi.playable(item: JellyfinItem): PlayableItem = item.toPlayable(streamUrl(item), imageUrl(item))

public class JellyfinClient(
    client: OkHttpClient,
    private val base: String,
    token: () -> String,
) : JellyfinApi {
    private val pi = HomePiCall(client, token, "jellyfin", unavailableIsNotSetUp = true)
    private val videos = ConcurrentHashMap<String, JellyfinVideo>()

    override suspend fun browse(parent: String?, start: Int): HomeAnswer<JellyfinListing> {
        val query = listOfNotNull(
            parent?.let { "parent=${URLEncoder.encode(it, Charsets.UTF_8)}" },
            "start=$start".takeIf { start > 0 },
        ).joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
        return pi.call("GET /jellyfin/browse$query", { Request.Builder().url("$base/jellyfin/browse$query").get() }) {
            TargetsJson.decodeFromString(JellyfinListing.serializer(), it).also(::rememberVideos)
        }
    }

    override suspend fun search(term: String): HomeAnswer<JellyfinListing> {
        val query = "?search=${URLEncoder.encode(term, Charsets.UTF_8)}"
        return pi.call("GET /jellyfin/browse$query", { Request.Builder().url("$base/jellyfin/browse$query").get() }) {
            TargetsJson.decodeFromString(JellyfinListing.serializer(), it).also(::rememberVideos)
        }
    }

    override suspend fun progress(ids: List<String>): HomeAnswer<JellyfinProgressList> {
        val path = "/jellyfin/progress?ids=${URLEncoder.encode(ids.joinToString(","), Charsets.UTF_8)}"
        return pi.call("GET $path", { Request.Builder().url("$base$path").get() }, JellyfinProgressList.serializer())
    }

    override suspend fun report(progress: JellyfinProgress): HomeAnswer<JellyfinProgress> {
        val body = TargetsJson.encodeToString(JellyfinProgress.serializer(), progress)
            .toRequestBody("application/json".toMediaType())
        return pi.call(
            "POST /jellyfin/progress ${progress.id}",
            { Request.Builder().url("$base/jellyfin/progress").post(body) },
            JellyfinProgress.serializer(),
        )
    }

    private fun rememberVideos(listing: JellyfinListing) =
        listing.items.forEach { item -> item.video?.let { videos[item.id] = it } }

    override fun videoOf(id: MediaItemId): JellyfinVideo? = id.jellyfinId()?.let(videos::get)

    override fun streamUrl(item: JellyfinItem): HttpUrl = HttpUrl.of("$base/${item.streamPath()}")

    override fun imageUrl(item: JellyfinItem): HttpUrl = HttpUrl.of("$base/${item.imagePath()}")
}
