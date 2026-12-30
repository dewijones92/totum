package com.dewijones92.totum.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleFormat
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.sending.inOneLine
import com.dewijones92.totum.playback.cast.control.FakeRenderer
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.eventually
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import androidx.media3.common.MediaItem as Media3Item

/** Through the real service, with a TV that is given a film from this phone and reads what it was given. */
class CaptionsAreOnTheTvFromTheStartTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val container = (context.applicationContext as TotumApplication).container
    private val controller = container.playbackController
    private val film = File(context.cacheDir, "a-film-with-captions.mp4")
    private val captions = listOf("en", "cy").associateWith { File(context.cacheDir, "a-film.$it.vtt") }
    private val tvs = mutableListOf<FakeRenderer>()
    private val thisTest = "${System.nanoTime()}"

    @Before
    fun aFilmWithCaptionsInTwoLanguages() {
        instrumentation.context.assets.open("clip.mp4").use { from -> film.outputStream().use(from::copyTo) }
        captions.forEach { (language, file) ->
            file.writeText("WEBVTT\n\n00:00:01.000 --> 00:01:20.000\nThe words are $language.\n")
        }
        eventually("the player is there", SLOW_MS) { controller.player != null }
        controller.setSubtitleLanguage("en")
        controller.setSpeed(1f)
    }

    @After
    fun letGo() {
        controller.disconnectNearby()
        eventually("the TV is let go", SLOW_MS) { controller.nearbyConnection.value == null }
        instrumentation.runOnMainSync {
            controller.player?.stop()
            controller.player?.clearMediaItems()
            container.playbackQueue.clear()
        }
        tvs.forEach(FakeRenderer::close)
        (captions.values + film).forEach(File::delete)
    }

    @Test
    fun aTvThatSaysNothingAboutSubtitlesGetsThemWhenTheItemGoesFromListenToWatch() = fromListenToWatch(SAYS_NOTHING)

    @Test
    fun aTvThatReadsSubtitlesGetsThemWhenTheItemGoesFromListenToWatch() = fromListenToWatch(READS_SUBTITLES)

    @Test
    fun aTvThatReadsNoneGetsThemInThePiecesWhenTheItemGoesFromListenToWatch() =
        fromListenToWatch(READS_NONE, beside = false)

    private fun fromListenToWatch(sink: String, beside: Boolean = true) {
        val tv = aTv(sink)
        play("a-talk", listening = true)
        eventually("the TV is sent its sound", SLOW_MS) { tv.sent() == 1 }

        play("a-talk")

        assertSentOnceMore(tv, before = 1, words = "en")
        val load = tv.loads().last().args
        val hasSidecar = "subtitles.srt" in load["CurrentURIMetaData"].orEmpty()
        assertEquals("sidecar beside the film", beside, hasSidecar)
        if (!beside) assertTrue("sent in pieces (HLS)", load.getValue("CurrentURI").endsWith(".m3u8"))
        eventually("the button knows that the TV took them", SLOW_MS) {
            controller.state.value?.sending?.captions.let {
                it?.language == "en" && it.fetched && it.beside == beside
            }
        }
    }

    @Test
    fun theItemAfterOneThatWasListenedToHasItsCaptions() {
        val tv = aTv(READS_SUBTITLES)
        play("a-talk", listening = true)
        eventually("the TV is sent its sound", SLOW_MS) { tv.sent() == 1 }

        play("a-film")

        assertSentOnceMore(tv, before = 1, words = "en")
    }

    @Test
    fun theFirstItemOnATvHasItsCaptions() {
        val tv = aTv(READS_SUBTITLES)

        play("a-film")

        assertSentOnceMore(tv, before = 0, words = "en")
    }

    /** As after a restart: the player was not told the language yet, and only the item brings it. */
    @Test
    fun anItemBringsThemToAPlayerThatDoesNotKnowTheLanguage() {
        val tv = aTv(READS_SUBTITLES)
        play("a-talk")
        assertSentOnceMore(tv, before = 0, words = "en")
        instrumentation.runOnMainSync {
            val player = controller.player!!
            player.trackSelectionParameters =
                player.trackSelectionParameters.buildUpon().setPreferredTextLanguage(null).build()
        }
        assertSentOnceMore(tv, before = 1, words = null)

        play("a-film")

        assertSentOnceMore(tv, before = 0, words = "en", item = titleOf("a-film"))
    }

    @Test
    fun theyMoveFromThePhoneToATvAndToAnotherOne() {
        play("a-film")
        eventually("it plays on the phone", SLOW_MS) { controller.state.value?.isPlaying == true }

        assertSentOnceMore(aTv(READS_SUBTITLES), before = 0, words = "en")
        assertSentOnceMore(aTv(SAYS_NOTHING), before = 0, words = "en")
    }

    @Test
    fun aFilmThatIsListenedToOnThePhoneHasThemOnATvOnceItIsWatched() {
        play("a-talk", listening = true)
        eventually("it plays on the phone", SLOW_MS) { controller.state.value?.isPlaying == true }
        val tv = aTv(READS_SUBTITLES)
        eventually("the TV is sent its sound", SLOW_MS) { tv.sent() == 1 }

        play("a-talk")

        assertSentOnceMore(tv, before = 1, words = "en")
    }

    @Test
    fun offAndOnAgainAndAnotherLanguageWhileItPlaysThere() {
        val tv = aTv(READS_SUBTITLES)
        play("a-film")
        assertSentOnceMore(tv, before = 0, words = "en")

        controller.setSubtitleLanguage(null)
        assertSentOnceMore(tv, before = 1, words = null)
        controller.setSubtitleLanguage("en")
        assertSentOnceMore(tv, before = 2, words = "en")
        controller.setSubtitleLanguage("cy")
        assertSentOnceMore(tv, before = 3, words = "cy")
    }

    @Test
    fun theyStayOffWhenTheyWereSwitchedOff() {
        controller.setSubtitleLanguage(null)
        val tv = aTv(READS_SUBTITLES)
        play("a-talk", listening = true)
        eventually("the TV is sent its sound", SLOW_MS) { tv.sent() == 1 }

        play("a-talk")

        assertSentOnceMore(tv, before = 1, words = null)
    }

    @Test
    fun anItemThatWasMadeReadyBeforeTheyWereSwitchedOffDoesNotBringThemBack() {
        val tv = aTv(READS_SUBTITLES)
        play("a-film")
        assertSentOnceMore(tv, before = 0, words = "en")
        val ready = madeReady("another-film")

        controller.setSubtitleLanguage(null)
        assertSentOnceMore(tv, before = 1, words = null)
        instrumentation.runOnMainSync {
            controller.player!!.setMediaItem(ready)
            controller.player!!.prepare()
        }

        assertSentOnceMore(tv, before = 2, words = null)
    }

    @Test
    fun anotherVolumeWritesNoLineAboutTheCastAndHowItWasSentStays() {
        val tv = aTv(READS_SUBTITLES)
        play("a-film")
        assertSentOnceMore(tv, before = 0, words = "en")
        val before = Diag.sink
        val said = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { level, tag, message, error ->
            before.write(level, tag, message, error)
            said += message
        }
        try {
            for (percent in 41..45) {
                controller.setNearbyVolume(percent)
                eventually("the volume is $percent there", SLOW_MS) { tv.volume == percent }
            }
            Thread.sleep(LONGER_THAN_A_SECOND_SENDING_MS)
        } finally {
            Diag.sink = before
        }

        assertEquals(emptyList<String>(), said.filter { it.startsWith("cast status") })
        val sending = controller.state.value?.sending?.inOneLine().orEmpty()
        assertTrue(sending, "captions en beside it" in sending)
    }

    /** As the app makes the next one. Its queue has no such item and takes it away again, so it is kept here. */
    private fun madeReady(id: String): Media3Item {
        val seen = AtomicReference<Media3Item>()
        val looks = object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                val player = controller.player ?: return
                val items = (0 until player.mediaItemCount).map(player::getMediaItemAt)
                items.find { it.mediaId == titleOf(id) }?.let(seen::set)
            }
        }
        instrumentation.runOnMainSync { controller.player!!.addListener(looks) }
        controller.armNext(item(id), localPath = film.absolutePath, subtitles = tracks())
        eventually("the next one is made ready", SLOW_MS) { seen.get() != null }
        instrumentation.runOnMainSync { controller.player!!.removeListener(looks) }
        return seen.get()
    }

    /** Connected, with nothing playing there yet unless it plays on the phone. */
    private fun aTv(sink: String): FakeRenderer {
        val tv = FakeRenderer(sink).also(tvs::add)
        val id = "uuid:a-test-tv-${tvs.size}"
        controller.connectNearby(
            DiscoveredDevice(
                id = id,
                name = "A test TV",
                host = "127.0.0.1",
                port = tv.port,
                protocol = DiscoveredProtocol.DLNA,
                descriptionUrl = tv.descriptionUrl,
            ),
        )
        eventually("the TV is connected", SLOW_MS) { controller.nearbyConnection.value?.deviceId == id }
        return tv
    }

    private fun play(id: String, listening: Boolean = false) = controller.play(
        item = item(id),
        localPath = film.absolutePath,
        subtitles = tracks(),
        audioOnly = listening,
    )

    private fun tracks() = captions.map { (language, file) ->
        SubtitleTrack(
            languageCode = language,
            label = language,
            url = HttpUrl.of("https://example.com/$language.vtt"),
            autoGenerated = false,
            format = SubtitleFormat.VTT,
            savedPath = file.absolutePath,
        )
    }

    private fun item(id: String) = MediaItem(
        id = MediaItemId(titleOf(id)),
        sourceId = SourceId("test"),
        title = titleOf(id),
        publishedAt = null,
        duration = null,
        mediaUrl = null,
    )

    /** Totum gives a TV the last item again when it connects, so each test has titles of its own. */
    private fun titleOf(id: String) = "$id-$thisTest"

    private fun FakeRenderer.loads(item: String = thisTest) = synchronized(calls) {
        calls.filter { it.action == LOAD && item in it.args["CurrentURIMetaData"].orEmpty() }
    }

    private fun FakeRenderer.sent(): Int = loads().size

    /** Once, for a second sending makes the film start, stop and start again. */
    private fun assertSentOnceMore(tv: FakeRenderer, before: Int, words: String?, item: String = thisTest) {
        eventually("the TV is sent the film", SLOW_MS) { tv.loads(item).size > before }
        Thread.sleep(LONGER_THAN_A_SECOND_SENDING_MS)
        val sent = tv.loads(item).drop(before)
        val wanted = listOf(words?.let { "The words are $it." })
        assertEquals("the words it was given at each sending", wanted, sent.map { wordsIn(it.args) })
    }

    /** What a TV would show that reads all it was given: the file beside the film, or the captions in the list. */
    private fun wordsIn(load: Map<String, String>): String? {
        val url = load.getValue("CurrentURI")
        val beside = Regex("http[^\"<]*/subtitles\\.srt").find(load["CurrentURIMetaData"].orEmpty())?.value
        val text = when {
            beside != null -> textAt(beside)
            url.endsWith(".m3u8") -> textAt(url).lines()
                .firstOrNull { "TYPE=SUBTITLES" in it && "DEFAULT=YES" in it }
                ?.let { textAt("${url.substringBeforeLast('/')}/subtitles/${firstNumberIn(it)}.vtt") }
            else -> null
        }
        return text?.let { Regex("The words are \\w+\\.").find(it)?.value }
    }

    private fun firstNumberIn(line: String) = Regex("URI=\"subtitles/(\\d+)").find(line)!!.groupValues[1]

    private fun textAt(url: String) = URL(url).openStream().use { it.readBytes() }.toString(Charsets.UTF_8)

    private companion object {
        const val LOAD = "SetAVTransportURI"
        const val SAYS_NOTHING = ""
        const val READS_SUBTITLES = "http-get:*:video/mp4:*,http-get:*:text/srt:*"
        const val READS_NONE = "http-get:*:video/mp4:*,http-get:*:application/x-mpegURL:*"
        const val SLOW_MS = 30_000L
        const val LONGER_THAN_A_SECOND_SENDING_MS = 3_000L
    }
}
