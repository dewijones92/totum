package com.dewijones92.totum.polite

import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.toldToWait
import com.dewijones92.totum.ytdlp.ChannelResult
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.PlayerWarmth
import com.dewijones92.totum.ytdlp.VideoSearchResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

class PoliteYtDlpEngine(
    private val delegate: YtDlpEngine,
    private val gate: PoliteGate,
    private val botBackOff: BotBackOff,
) : YtDlpEngine by delegate {

    override suspend fun extract(url: HttpUrl): ExtractionResult {
        val what = "yt-dlp extract ${videoIdOf(url)}"
        if (!botBackOff.allows(what)) {
            return ExtractionResult.Failure.Extractor("$BACKING_OFF (Sign in to confirm you’re not a bot, earlier)")
        }
        val result = gate.passing(what) { delegate.extract(url) }
        if (result is ExtractionResult.Success) botBackOff.served(what) else noteRefusal(what, result.toString())
        return result
    }

    override fun download(request: DownloadRequest): Flow<DownloadEvent> = channelFlow {
        val what = "yt-dlp download ${videoIdOf(request.url)}"
        if (!botBackOff.allows(what)) {
            send(DownloadEvent.Failed(ExtractionResult.Failure.Extractor(BACKING_OFF), botBackOff.until.value))
            return@channelFlow
        }
        val first = mutableListOf<DownloadEvent>()
        var served = false
        fun seen(event: DownloadEvent): DownloadEvent {
            if (event is DownloadEvent.Failed) return withItsWait(what, event)
            if (event !is DownloadEvent.Started && !served) {
                served = true
                botBackOff.served(what)
            }
            return event
        }
        val rest = gate.passing(what) {
            val source = produce(capacity = Channel.UNLIMITED) { delegate.download(request).collect { send(it) } }
            for (event in source) {
                first += seen(event)
                if (event !is DownloadEvent.Started) break
            }
            source
        }
        first.forEach { send(it) }
        for (event in rest) {
            send(seen(event))
        }
    }

    override suspend fun solveN(challenges: List<String>, playerUrl: String): Map<String, String> =
        gate.passing("yt-dlp solve n") { delegate.solveN(challenges, playerUrl) }

    override suspend fun solveSignatures(challenges: List<String>, playerUrl: String): Map<String, String> =
        gate.passing("yt-dlp solve signature") { delegate.solveSignatures(challenges, playerUrl) }

    override suspend fun warmPlayer(playerUrl: String): PlayerWarmth =
        gate.passing("yt-dlp warm player") { delegate.warmPlayer(playerUrl) }

    override suspend fun searchVideos(query: String, maxResults: Int): VideoSearchResult =
        gate.passing("yt-dlp search") { delegate.searchVideos(query, maxResults) }

    override suspend fun fetchChannel(url: HttpUrl, maxVideos: Int): ChannelResult =
        gate.passing("yt-dlp channel") { delegate.fetchChannel(url, maxVideos) }

    private fun withItsWait(what: String, failed: DownloadEvent.Failed): DownloadEvent.Failed {
        val said = failed.reason.toString()
        noteRefusal(what, said)
        return if (toldToWait(said)) failed.copy(askAgainAtMs = botBackOff.until.value) else failed
    }

    private fun noteRefusal(what: String, said: String) {
        when {
            toldToWait(said) -> {
                Diag.log("polite", "dewidebug $what was told to wait by YouTube: ${said.take(SAID_CHARS)}")
                botBackOff.refused(what)
            }
            TOO_MANY.containsMatchIn(said) -> gate.tooManyRequests(what, retryAfterMs = null)
        }
    }

    private fun videoIdOf(url: HttpUrl) = url.value.substringAfter("watch?v=").take(VIDEO_ID_LENGTH)

    companion object {
        const val BACKING_OFF = "anonymous YouTube is backing off after a bot check"
        private const val VIDEO_ID_LENGTH = 11
        private const val SAID_CHARS = 300
        private val TOO_MANY = Regex("""HTTP Error 429|Too Many Requests""", RegexOption.IGNORE_CASE)
    }
}
