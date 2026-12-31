package com.dewijones92.totum.cast

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.karaoke.Singer
import com.dewijones92.totum.karaoke.orNull
import com.dewijones92.totum.playback.cast.PrefsPairedTvs
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.TvTimings
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.MadeUpKaraokePage
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.support.SilentWav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/** The real service, with a page and a TV that go away by themselves: the item waits here, paused (ADR 336). */
class ADeviceThatGoesAwayPausesHereTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = (context.applicationContext as TotumApplication).container
    private val controller = container.playbackController
    private val file = File(context.cacheDir, "goes-away.wav")
    private val item = MediaItem(
        id = MediaItemId("goes-away"),
        sourceId = SourceId("test"),
        title = "goes away",
        publishedAt = null,
        duration = null,
        mediaUrl = null,
    )
    private lateinit var page: StandInPage

    /** Through the queue, like every start in the app: that is what ends a rescue the last test left at work. */
    @Before
    fun itPlaysHere(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        Breadcrumbs.clear()
        file.writeBytes(SilentWav.bytes(SECONDS))
        until("the media controller connects") { controller.player != null }
        controller.setSkipSilence(false)
        container.playbackQueue.clear()
        container.playbackQueue.playNow(PlayableItem(item, PlayHandle.Podcast(localPath = file.absolutePath)))
        until("it plays on the phone") { controller.state.value?.let { it.itemId == item.id && it.isPlaying } == true }
        controller.seekTo(STARTS_AT_MS)
        until("it plays from its place") {
            controller.state.value?.let { it.isPlaying && it.positionMs >= STARTS_AT_MS } == true
        }
    }

    @After
    fun tidy(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        controller.disconnectNearby()
        controller.playOnScreen(null)
        controller.player?.stop()
        controller.player?.clearMediaItems()
        PrefsPairedTvs(context).forget(TV_ID)
        file.delete()
    }

    @Test
    fun aPageThatIsClosedLeavesTheItemPausedHereAndCanTakeItAgain(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        itPlaysOnThePage()
        calls { page.says(THERE_MS) }
        until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= THERE_MS }

        calls { page.closes() }

        assertWaitsHere(PAGE_NAME)

        calls { page.opens() }
        until("the page is offered again") { controller.screens.value.present.any { it.id == page.id } }
        assertEquals("it asks for nothing by itself", false, controller.player?.playWhenReady)
        calls { page.asksToWatch() }
        until("Watch here takes it from its place") { page.loadedAt() >= THERE_MS }
        calls { page.says(THERE_MS + 1_000) }
        until("and it plays there") {
            controller.castDevice.value == PAGE_NAME && controller.state.value?.isPlaying == true
        }
        assertNull(controller.wentAway.value)
    }

    /** The app shows Play as soon as it hears of the loss, and the player still says for a moment that it plays. */
    @Test
    fun playThatIsPressedAtOncePlaysItHere(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        itPlaysOnThePage()
        calls { page.says(THERE_MS) }
        until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= THERE_MS }

        // Unconfined, so Play is pressed in the moment of the news and not after the player's own word has come in too.
        val pressed = launch(Dispatchers.Unconfined) {
            controller.wentAway.first { it != null }
            controller.togglePlayPause()
        }
        calls { page.closes() }
        assertNotNull("nothing told of the loss", withTimeoutOrNull(TIMEOUT_MS) { pressed.join() })

        until("it plays here, from there") {
            val now = controller.state.value
            controller.castDevice.value == null && now?.isPlaying == true && now.positionMs >= THERE_MS
        }
        delay(SETTLES_MS)
        assertEquals("not for long. ${trail()}", true, controller.state.value?.isPlaying)
        assertEquals("not for long. ${trail()}", true, controller.player?.playWhenReady)
    }

    @Test
    fun disconnectOnThePagePausesItHereAndThePageStaysOnOffer(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        itPlaysOnThePage()
        calls { page.says(THERE_MS) }
        until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= THERE_MS }

        calls { page.disconnects() }

        assertWaitsHere(PAGE_NAME)
        assertTrue(controller.screens.value.present.any { it.id == page.id })
    }

    @Test
    fun aPageThatIsFetchedAgainGoesOnThere(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        itPlaysOnThePage()
        calls { page.says(THERE_MS) }
        until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= THERE_MS }

        calls { page.closes() }
        until("nothing counts as heard while it is away") { controller.state.value?.isPlaying == false }
        delay(RELOAD_MS)
        page = page.fetchedAgain()
        calls { page.opens() }
        until("it is given the item again, where it was") {
            calls { page.says(0, load = 0) }
            page.loadedAt() in THERE_MS..THERE_MS + COUNTED_ON_MS
        }
        repeat(STEADY_S) {
            calls { page.says(THERE_MS + it * 1_000L) }
            delay(1_000)
        }

        assertEquals(PAGE_NAME, controller.castDevice.value)
        assertEquals(true, controller.state.value?.isPlaying)
        assertNull(controller.wentAway.value)
    }

    /** The singer was taken away while the page played, so the phone needs the other file, and loads it by itself. */
    @Test
    fun aSongThatNeedsItsOtherFileHereStaysPausedToo(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        val film = InstrumentationRegistry.getInstrumentation().context.assets.open("clip.mp4").use { it.readBytes() }
        val before = container.karaoke.settings.value
        val songs = MadeUpKaraokePage(film, picture = ByteArray(0))
        val withoutTheSinger = songs.address.removeSuffix("/sing") + MadeUpKaraokePage.WITHOUT_SINGER
        try {
            container.karaoke.setAddress(songs.address)
            container.karaoke.setVolumes(null)
            container.karaoke.setSinger(Singer.ON)
            val song = requireNotNull(container.karaoke.songs().orNull()).single().toPlayable()
            container.playbackQueue.playNow(song)
            until("the song plays") {
                controller.state.value?.let { it.itemId == song.item.id && it.isPlaying } == true
            }
            goesToThePage()
            until("the page is given the song") { page.loadedAt() >= 0 }
            calls { page.says(IN_THE_SONG_MS) }
            until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= IN_THE_SONG_MS }
            container.karaoke.setSinger(Singer.OFF)

            calls { page.closes() }

            until("the phone hears that it is gone") { controller.wentAway.value?.itemId == song.item.id }
            until("the phone has the other file") { source() == withoutTheSinger }
            assertStaysPausedAt(IN_THE_SONG_MS)
            controller.setPlaying(true)
            until("a touch plays it here") { controller.state.value?.isPlaying == true }
        } finally {
            container.karaoke.setAddress(before.address)
            container.karaoke.setVolumes(before.volumes)
            container.karaoke.setSinger(before.singer)
            songs.close()
        }
    }

    @Test
    fun aTvThatIsClosedLeavesTheItemPausedHere(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        onATvThatIsClosedAfter {}

        assertWaitsHere(TV_NAME)
    }

    @Test
    fun anItemThatWasOverOnTheTvIsNotToldToWaitHere(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        container.appPreferences.setAutoPlayNext(false)
        onATvThatIsClosedAfter { tv ->
            tv.becomes(tv.state.copy(positionMs = SECONDS * 1_000L - 500))
            until("the phone knows that it is near its end") {
                (controller.state.value?.positionMs ?: 0) >= SECONDS * 1_000L - 500
            }
            tv.becomes(tv.state.copy(playing = false, ended = true))
            until("the phone hears its end") { controller.state.value?.hasEnded == true }
        }

        until("the phone hears that the TV is gone") { controller.wentAway.value != null }
        assertEquals("the phone does not know that it was over. ${trail()}", true, controller.wentAway.value?.wasOver)
        delay(SETTLES_MS)
        assertEquals("it plays aloud. ${trail()}", false, controller.player?.playWhenReady)
        assertTrue("a finished item is said to wait. ${trail()}", Breadcrumbs.snapshot().none { SAVED in it.message })
    }

    private suspend fun onATvThatIsClosedAfter(more: suspend (FakeTvPlayer) -> Unit) {
        val player = FakeTvPlayer()
        val tv = TvReceiver(
            memory = FakeMemory(),
            facts = { TvFacts(TV_ID, TV_NAME, "AVC:1080", 1080) },
            player = player,
            timings = TvTimings(reportMs = 100, retryMs = 100, lostAfterMs = 60_000),
            newPin = { PIN },
            onFace = {},
        )
        try {
            val port = tv.start(0)
            calls { pairWith(port) }
            controller.connectNearby(
                DiscoveredDevice(
                    id = "totum-tv-$TV_ID",
                    name = TV_NAME,
                    host = HERE,
                    port = port,
                    protocol = DiscoveredProtocol.TOTUM_TV,
                    deviceId = TV_ID,
                    requiresPairing = true,
                ),
                credentials = null,
            )
            until("the TV is sent the item") { player.lastLoad != null }
            player.becomes(player.state.copy(playing = true, positionMs = THERE_MS))
            until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= THERE_MS }
            more(player)
        } finally {
            calls { tv.stop() }
        }
    }

    @Test
    fun theOnesOwnChoiceOfThisPhonePlaysOnHere(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        itPlaysOnThePage()
        calls { page.says(THERE_MS) }
        until("the phone knows the place") { (controller.state.value?.positionMs ?: 0) >= THERE_MS }

        controller.playOnScreen(null)

        until("it plays on the phone, from there") {
            val now = controller.state.value
            controller.castDevice.value == null && now?.isPlaying == true && now.positionMs >= THERE_MS
        }
        assertNull(controller.wentAway.value)
    }

    private suspend fun itPlaysOnThePage() {
        goesToThePage()
        until("the page is given the item") { page.loadedAt() >= STARTS_AT_MS }
    }

    private suspend fun goesToThePage() {
        until("the page has an address") { controller.screens.value.pageUrl != null }
        page = StandInPage(controller.screens.value.pageUrl!!)
        calls { page.opens() }
        until("the page is offered") { controller.screens.value.present.any { it.id == page.id } }
        controller.playOnScreen(page.id)
    }

    /** Paused, silent and at the place that was heard there, now and some seconds later. */
    private suspend fun assertWaitsHere(device: String) {
        until("the phone hears that it is gone") { controller.wentAway.value != null }
        assertEquals(device, controller.wentAway.value?.device)
        assertEquals(item.id, controller.wentAway.value?.itemId)
        until("the phone has the item") { controller.castDevice.value == null && controller.state.value != null }
        assertStaysPausedAt(THERE_MS)
        val saved = container.playbackProgressStore.resumePositionMs(item.id)
        assertNotNull("no place saved. ${trail()}", saved)
        assertTrue("saved $saved", saved!! in THERE_MS..THERE_MS + COUNTED_ON_MS)
    }

    private fun source() = controller.player?.currentMediaItem?.localConfiguration?.uri?.toString()

    /** The app shows it as paused a moment before the player says so, as at [playThatIsPressedAtOncePlaysItHere]. */
    private suspend fun assertStaysPausedAt(thereMs: Long) {
        until("the player says that it is paused, as the app says already", SETTLES_MS) {
            assertEquals("the app says that it plays. ${trail()}", false, controller.state.value?.isPlaying)
            controller.player?.playWhenReady == false
        }
        repeat(LISTEN_S) {
            val now = controller.state.value
            assertEquals("it plays aloud. ${trail()}", false, now?.isPlaying)
            assertEquals("it is to play. ${trail()}", false, controller.player?.playWhenReady)
            assertTrue("not where it was: $now", (now?.positionMs ?: 0) in thereMs..thereMs + COUNTED_ON_MS)
            delay(1_000)
        }
    }

    private fun pairWith(port: Int) {
        val paired = PrefsPairedTvs(context)
        val calls = TvCalls(HERE, port)
        val asked = (calls.startPairing(paired.phoneId, paired.phoneName) as TvAnswer.Yes).value
        paired.keep(TV_ID, (calls.finishPairing(asked, paired.phoneId, PIN) as TvAnswer.Yes).value)
    }

    private suspend fun <T> calls(ask: () -> T): T = withContext(Dispatchers.IO) { ask() }

    private suspend fun until(what: String, withinMs: Long = TIMEOUT_MS, isTrue: suspend () -> Boolean) {
        val came = withTimeoutOrNull(withinMs) {
            while (!isTrue()) delay(PlaybackWaits.POLL_MS)
            true
        }
        assertEquals("not in time: $what. ${trail()}", true, came)
    }

    private fun trail() = "state=${controller.state.value} trail=" +
        Breadcrumbs.snapshot().takeLast(TRAIL).map { it.message }

    /** What the browser does: the calls of `screen.html`, in its words. */
    private class StandInPage(private val url: String, val id: String = "pc-${UUID.randomUUID()}") {
        private val tab = UUID.randomUUID().toString().take(8)
        private var load: Long? = null

        fun fetchedAgain() = StandInPage(url, id)

        fun opens() = ask("hello", "name" to PAGE_NAME, "codecs" to "AVC:1080", "height" to "1080")

        fun closes() = ask("bye")

        fun disconnects() = ask("do", "action" to "disconnect")

        fun asksToWatch() = ask("watch")

        fun says(positionMs: Long, load: Long? = this.load) =
            ask("state", "pos" to "$positionMs", "playing" to "1", "load" to "${load ?: 0}")

        /** Where the last load tells it to start, or -1 before there is one. */
        suspend fun loadedAt(): Long = withContext(Dispatchers.IO) {
            val told = JSONArray(ask("poll", "after" to "0"))
            val last = (0 until told.length()).map { told.getJSONObject(it).getJSONObject("command") }
                .lastOrNull { it.getString("do") == "load" }
            load = last?.getLong("load")
            last?.getLong("pos") ?: -1
        }

        private fun ask(call: String, vararg more: Pair<String, String>): String {
            val key = url.substringAfter("#key=")
            val said = (listOf("key" to key, "id" to id, "tab" to tab) + more)
                .joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
            val line = URL("${url.substringBefore('#')}/$call?$said").openConnection() as HttpURLConnection
            line.connectTimeout = CALL_MS
            line.readTimeout = CALL_MS
            check(line.responseCode == HttpURLConnection.HTTP_OK) { "$call answered ${line.responseCode}" }
            return line.inputStream.use { it.readBytes().decodeToString() }
        }
    }

    private companion object {
        const val PAGE_NAME = "A test page"
        const val TV_NAME = "A test TV"
        const val SAVED = "ms: $TV_NAME went away by itself"
        const val HERE = "127.0.0.1"
        const val PIN = "246810"
        const val TIMEOUT_MS = 40_000L
        const val CALL_MS = 30_000
        const val SECONDS = 300
        const val STARTS_AT_MS = 20_000L
        const val THERE_MS = 120_000L
        const val IN_THE_SONG_MS = 45_000L

        /** A page and a TV are believed to have played on this long after their last report, up to their goodbye. */
        const val COUNTED_ON_MS = 6_000L
        const val RELOAD_MS = 2_000L

        /** The controller hears that the device is gone before it hears that its player is paused: `WaitsHere`. */
        const val SETTLES_MS = 2_000L
        const val STEADY_S = 10
        const val LISTEN_S = 5
        const val TRAIL = 40
    }
}
