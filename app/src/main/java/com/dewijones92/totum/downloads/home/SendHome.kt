package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.torrent.HomeTorrentServer
import com.dewijones92.totum.data.torrent.PreparedTorrent
import com.dewijones92.totum.data.torrent.TorrentFileRole
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.placeholderFor
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.sharedWatchUrl
import java.net.URLDecoder

sealed interface Sent {
    data class Video(val title: String) : Sent
    data class Torrent(val name: String, val files: Int) : Sent
    data class Waiting(val title: String, val becauseOffline: Boolean) : Sent
    data class Refused(val why: NotSent) : Sent
}

enum class NotSent(val words: String) {
    NO_HOME("no home server is set up"),
    NO_LINK("not a YouTube or magnet link"),
    NO_VIDEO_ID("no video id in the link"),
    NO_TORRENTS("no torrent server on the Pi"),
    NOT_PREPARED("the torrent could not be prepared"),
    NOTHING_PLAYABLE("the torrent has nothing playable"),
}

class SendHome(
    private val home: HomeDownloads,
    private val torrents: () -> HomeTorrentServer?,
    private val describe: suspend (HttpUrl) -> MediaItem?,
    private val choice: () -> DownloadChoice?,
    private val operations: Operations? = null,
    private val remember: suspend (PreparedTorrent) -> Unit = {},
) {
    suspend fun send(text: String?): Sent {
        val shared = text.orEmpty()
        if (!home.available) return refused(NotSent.NO_HOME, shared)
        val magnet = MAGNET.find(shared)?.value
        return if (magnet != null) torrent(magnet) else video(shared)
    }

    private suspend fun video(shared: String): Sent {
        val url = sharedWatchUrl(shared) ?: return refused(NotSent.NO_LINK, shared)
        val item = describe(url) ?: placeholderFor(url, SOURCE) ?: return refused(NotSent.NO_VIDEO_ID, shared)
        val chosen = chosenForHome(choice())
        Diag.log("home", "shared to send home: \"${item.title}\" as ${chosen.stored}")
        return when (val started = home.startNow(PlayableItem(item, PlayHandle.Video(url)), chosen)) {
            is Started.Held -> Sent.Waiting(item.title, started.becauseOffline)
            else -> Sent.Video(item.title)
        }
    }

    private suspend fun torrent(magnet: String): Sent {
        val server = torrents() ?: return refused(NotSent.NO_TORRENTS, magnet)
        val prepared = operations.showing("send-home:${magnet.hashCode()}", "🏠 Preparing a shared torrent on the Pi") {
            server.prepare(TorrentLink.Magnet(magnet))
        }
        if (prepared == null) return notPrepared(magnet)
        val bare = TorrentPlayables.queueItems(server, prepared)
        if (bare.isEmpty()) return refused(NotSent.NOTHING_PLAYABLE, magnet)
        val files = TorrentPlayables.withPoster(bare, TorrentPlayables.posterFor(server, prepared))
        remember(prepared)
        val details = TorrentPlayables.details(prepared)
        val wanted = files.filter { details[it.item.id]?.role != TorrentFileRole.EXTRA }
        Diag.log(
            "home",
            "shared magnet to send home: \"${prepared.name}\", ${files.size} playable file(s), sending " +
                "${wanted.size} main file(s); ${files.size - wanted.size} extra(s) stay on the torrent",
        )
        wanted.forEach { home.start(it, null) }
        return Sent.Torrent(prepared.name, wanted.size)
    }

    private suspend fun notPrepared(magnet: String): Sent {
        if (!home.unreachableNow()) return refused(NotSent.NOT_PREPARED, magnet)
        val name = magnetName(magnet)
        val held = home.holdShared(magnet, name)
        Diag.log("home", "shared magnet \"$name\" held until home can be reached [phoneOffline=${held.becauseOffline}]")
        return Sent.Waiting(name, held.becauseOffline)
    }

    private fun magnetName(magnet: String): String =
        DISPLAY_NAME.find(magnet)?.groupValues?.get(1)
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
            ?: "a shared torrent"

    private fun refused(why: NotSent, text: String): Sent {
        Diag.log("home", "shared text not sent home: ${why.words} [${text.take(LOGGED)}]")
        return Sent.Refused(why)
    }

    private companion object {
        val MAGNET = Regex("""magnet:\?\S+""")
        val DISPLAY_NAME = Regex("""[?&]dn=([^&\s]+)""")
        val SOURCE = SourceId("shared")
        const val LOGGED = 120
    }
}

fun chosenForHome(remembered: DownloadChoice?): DownloadChoice = remembered ?: DownloadChoice.Video(null)

private val SHARED_SOURCE = SourceId("shared")

fun AppContainer.sendHome(): SendHome = SendHome(
    homeDownloads,
    { homeTorrentServer },
    { url -> videoPlaybackLauncher.describe(url, SHARED_SOURCE) },
    { appPreferences.settings.value.downloadChoice },
    operations,
    { prepared -> torrentsSeen?.remember(prepared) },
)
