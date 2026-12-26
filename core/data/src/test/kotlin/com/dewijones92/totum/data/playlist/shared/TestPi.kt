package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall

/** The Pi's side without HTTP, over a connection that a test can break. */
internal class TestPi(var clock: Long = 1_750_000_000_000) : PlaylistSyncApi {
    var book = SharedPlaylistBook.empty("book", "run0")
    var asks = 0
        private set
    var refusing: HomeAnswer.No? = null

    /** Called for each ask: true loses the answer after the Pi has done the work. */
    var losesAnswer: (Int) -> Boolean = { false }
    var losesAsk: (Int) -> Boolean = { false }
    val heard = mutableListOf<PlaylistAsk>()
    private var starts = 0

    override suspend fun sync(ask: PlaylistAsk): HomeAnswer<PlaylistNews> {
        refusing?.let { return it }
        val number = asks++
        if (losesAsk(number)) return LOST
        val sent = SharedPlaylistJson.encodeToString(PlaylistAsk.serializer(), ask)
        val got = SharedPlaylistJson.decodeFromString(PlaylistAsk.serializer(), sent)
        heard += got
        val done = book.hear(got, clock)
        book = done.book
        if (losesAnswer(number)) return LOST
        val answer = SharedPlaylistJson.encodeToString(PlaylistNews.serializer(), done.news)
        return HomeAnswer.Ok(SharedPlaylistJson.decodeFromString(PlaylistNews.serializer(), answer))
    }

    fun restart() {
        book = book.withANewRun("run${++starts}")
    }

    companion object {
        val LOST = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
        val TOO_OLD = HomeAnswer.No(HomePiCall.NEEDS_UPDATING, 404, piTooOld = true)
    }
}
