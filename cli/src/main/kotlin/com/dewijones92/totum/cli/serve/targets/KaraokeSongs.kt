package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.KaraokeHidden
import com.dewijones92.totum.cli.serve.NotOutside
import com.dewijones92.totum.cli.serve.isOutside
import com.dewijones92.totum.cli.serve.outsideOnly
import com.dewijones92.totum.cli.serve.staysOutside
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.isKaraoke
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.karaokeSong
import com.dewijones92.totum.karaoke.KaraokeAddress
import com.dewijones92.totum.karaoke.KaraokeAnswer
import com.dewijones92.totum.karaoke.KaraokeFileKind
import com.dewijones92.totum.karaoke.KaraokePage
import com.dewijones92.totum.karaoke.KaraokeProblem
import com.dewijones92.totum.karaoke.KaraokeReader
import com.dewijones92.totum.karaoke.Singer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/**
 * The songs of the karaoke pages that phones named. The Pi keeps a page's address in memory only, and looks a song up
 * at each start, because the page's other addresses change with each release (ADR 330).
 */
internal class KaraokeSongs(client: OkHttpClient, private val mayReach: (InetAddress) -> Boolean = ::isOutside) {
    private val dns = client.dns

    /** A page can send on to another host, so every name that is asked for is left out of the log. */
    private val http = client.newBuilder().dns(
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (!canLeadOutside(hostname)) throw NotOutside(NO_DOT)
                KaraokeHidden.host(hostname)
                return dns.lookup(hostname)
            }
        },
    ).build()
    private val texts = OkHttpTextFetcher(http.outsideOnly(mayReach))
    private val pageOf = ConcurrentHashMap<String, String>()
    private val whyNot = ConcurrentHashMap<String, String>()

    @Volatile
    private var newest: KaraokePageAsk? = null

    /** Remembers the page of the songs in [request], or says why they cannot play here. */
    suspend fun refusal(request: TargetQueueRequest): String? {
        val songs = request.items.filter { it.isKaraoke }
        if (songs.isEmpty()) return null
        val ask = request.karaoke?.inOneWay() ?: return NO_PAGE
        val why = refusal(ask)
        Diag.log("targets", "dewidebug ${songs.size} karaoke song(s) sent with $ask -> ${why ?: "taken"}")
        if (why == null) songs.forEach { pageOf[it.itemId] = ask.address }
        return why
    }

    /** A phone names its page again with what it asks of a device that holds a song: a new start had forgotten it. */
    suspend fun hear(named: KaraokePageAsk) {
        val ask = named.inOneWay()
        if (ask == newest) return
        val why = refusal(ask)
        Diag.log("targets", "dewidebug a phone named $ask again -> ${why ?: "taken"}")
    }

    /** The same page can be typed with a last slash or without one. */
    private fun KaraokePageAsk.inOneWay() = copy(address = KaraokeAddress.parse(address)?.value ?: address)

    private suspend fun refusal(ask: KaraokePageAsk): String? {
        val host = KaraokeAddress.parse(ask.address)?.host ?: return NO_PAGE
        if (!canLeadOutside(host)) return AT_HOME
        KaraokeHidden.host(host)
        if (isAtHome(host)) return AT_HOME
        newest = ask
        return null
    }

    /** A name that leads nowhere is not at home: the look-up will say that the page does not answer. */
    private suspend fun isAtHome(host: String): Boolean = withContext(Dispatchers.IO) {
        try {
            !dns.lookup(host.removeSurrounding("[", "]")).all(mayReach)
        } catch (e: UnknownHostException) {
            Diag.log("targets", "dewidebug the karaoke page's name leads nowhere: ${e.javaClass.simpleName}")
            false
        }
    }

    suspend fun lookUp(item: PlayableItem, picture: Boolean): String? {
        val song = item.item.karaokeSong ?: return null
        val id = item.item.id.value
        val kind = if (picture) KaraokeFileKind.FILM else KaraokeFileKind.SOUND
        val latest = newest
        val cameWith = pageOf[id]
        val singer = if (latest?.singer == false) Singer.OFF else Singer.ON
        val (page, answer) = onItsPageOrTheNewest(id, latest?.address) { address ->
            KaraokePage({ address.orEmpty() }, KaraokeReader(::read)).lookUp(song, kind, singer)
        }
        val found = (answer as? KaraokeAnswer.Ok)?.value?.choice?.file
        val why = when {
            answer is KaraokeAnswer.No -> wordsFor(answer.why)
            found == null || !http.staysOutside(found.address.value, mayReach) -> AT_HOME
            else -> null
        }
        Diag.log("targets", "dewidebug $id: $kind, asked for singer=$singer -> ${why ?: "singer=${found?.singer}"}")
        if (why != null) {
            whyNot[id] = why
            return null
        }
        whyNot.remove(id)
        // A phone can have sent the song again, with another page, while this one was asked.
        page?.let { if (cameWith == null) pageOf.putIfAbsent(id, it) else pageOf.replace(id, cameWith, it) }
        return found?.address?.value?.also(KaraokeHidden::file)
    }

    /** A song can wait in a queue for days. When its page is not there any more, the one named last is asked. */
    private suspend fun <T> onItsPageOrTheNewest(
        id: String,
        latest: String?,
        lookUp: suspend (String?) -> KaraokeAnswer<T>,
    ): Pair<String?, KaraokeAnswer<T>> {
        val own = pageOf[id]?.takeIf { it != latest } ?: return latest to lookUp(latest)
        val first = lookUp(own)
        val why = (first as? KaraokeAnswer.No)?.why
        if (latest == null || why !in MOVED_PERHAPS) return own to first
        val second = lookUp(latest)
        val isThere = second is KaraokeAnswer.Ok
        Diag.log("targets", "dewidebug $id is not on the page it came with ($why); on the newest one=$isThere")
        return if (isThere) latest to second else own to first
    }

    fun whyNone(item: PlayableItem): String = whyNot[item.item.id.value] ?: wordsFor(KaraokeProblem.NO_ANSWER)

    /** Says only what kind of failure it was: the text of one names the host. */
    private suspend fun read(address: HttpUrl): KaraokeAnswer<String> = when (val read = texts.fetch(address)) {
        is FetchResult.Success -> KaraokeAnswer.Ok(read.body)
        is FetchResult.Failure -> KaraokeAnswer.No(KaraokeProblem.ofNoFile(read.httpStatus)).also {
            Diag.warn("targets", "dewidebug the karaoke page: ${it.why} [http=${read.httpStatus} kind=${read.kind}]")
        }
    }

    private fun wordsFor(why: KaraokeProblem): String = when (why) {
        KaraokeProblem.NO_ADDRESS -> NO_PAGE
        KaraokeProblem.NO_ANSWER -> "the karaoke page does not answer"
        KaraokeProblem.NOT_THERE -> "the karaoke page is not at its address"
        KaraokeProblem.NEWER_THAN_THIS_APP -> "the karaoke page is newer than the home server understands"
        KaraokeProblem.NOT_UNDERSTOOD -> "the home server cannot read the karaoke page"
        KaraokeProblem.SONG_IS_GONE -> "the song is not on the karaoke page any more"
        KaraokeProblem.NO_FILE_FOR_THIS -> "the karaoke page has no file of it for this device"
    }

    private companion object {
        /** A name without a dot is one of the home network. As a hidden name it would take words out of other lines. */
        fun canLeadOutside(host: String): Boolean = '.' in host.trimEnd('.') || ':' in host

        /** Not understood too: an old address can be left with an ordinary web page. */
        val MOVED_PERHAPS = setOf(
            KaraokeProblem.NOT_THERE,
            KaraokeProblem.NO_ANSWER,
            KaraokeProblem.SONG_IS_GONE,
            KaraokeProblem.NOT_UNDERSTOOD,
        )
        const val NO_DOT = "a name without a dot"
        const val NO_PAGE = "🎤 the home server does not know the karaoke page; send the song again from the phone"
        const val AT_HOME = "🏠 the karaoke page is on the home network, where the home server does not go for songs"
    }
}
