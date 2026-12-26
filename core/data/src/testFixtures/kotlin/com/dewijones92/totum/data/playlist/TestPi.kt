package com.dewijones92.totum.data.playlist

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.playlist.shared.PlaylistAsk
import com.dewijones92.totum.data.playlist.shared.PlaylistNews
import com.dewijones92.totum.data.playlist.shared.PlaylistSyncApi
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistBook
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistJson
import com.dewijones92.totum.data.playlist.shared.hear

/** The Pi's side without HTTP, over a connection that a test can break. */
public class TestPi(public var clock: Long = 1_750_000_000_000) : PlaylistSyncApi {
    public var book: SharedPlaylistBook = SharedPlaylistBook.empty("book", "run0")
    public var asks: Int = 0
        private set
    public var refusing: HomeAnswer.No? = null

    /** Called for each ask: true loses the answer after the Pi has done the work. */
    public var losesAnswer: (Int) -> Boolean = { false }
    public var losesAsk: (Int) -> Boolean = { false }
    public val heard: MutableList<PlaylistAsk> = mutableListOf()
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

    public fun restart() {
        book = book.withANewRun("run${++starts}")
    }

    public companion object {
        public val LOST: HomeAnswer.No = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
        public val TOO_OLD: HomeAnswer.No = HomeAnswer.No(HomePiCall.NEEDS_UPDATING, 404, piTooOld = true)
    }
}
