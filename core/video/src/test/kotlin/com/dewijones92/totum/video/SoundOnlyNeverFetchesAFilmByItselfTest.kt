package com.dewijones92.totum.video

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadOrigin
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.HttpDownloadStrategy
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.TooBigForItsSound
import com.dewijones92.totum.data.download.phoneDownloadRoutes
import com.dewijones92.totum.data.download.withDownloadOrigin
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.TeeProgress
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.video.AMadeUpSite.Companion.film
import com.dewijones92.totum.video.AMadeUpSite.Companion.sound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.minutes

/**
 * On 29 Dec 2026 the queue's own sound-only download fetched a film of 1.05 GB for a video of 43 minutes. Here the
 * phone's whole chain of routes runs, from the download manager down, over a site that has only films (ADR 345).
 */
class SoundOnlyNeverFetchesAFilmByItselfTest {

    @get:Rule val temp = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val server = MockWebServer()
    private val soundBytes = ByteArray(2_000) { it.toByte() }
    private val told = CopyOnWriteArrayList<TooBigForItsSound>()

    @Before fun serve() {
        Breadcrumbs.clear()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val (from, to) = request.headers["Range"]!!.removePrefix("bytes=").split('-').map(String::toInt)
                return MockResponse.Builder().code(206)
                    .body(okio.Buffer().write(soundBytes.copyOfRange(from, to + 1)))
                    .addHeader("Content-Range", "bytes $from-$to/${soundBytes.size}").build()
            }
        }
        server.start()
    }

    @After fun stop() {
        scope.cancel()
        server.close()
    }

    private val signedInSound: HttpUrl
        get() = HttpUrl.of(
            server.url("/videoplayback?itag=251&clen=${soundBytes.size}&mime=audio%2Fwebm&dur=2580.1").toString(),
        )

    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=made-up")
    private val talk = PlayableItem(
        MediaItem(
            MediaItemId("made-up"),
            SourceId("yt"),
            "A made-up talk",
            publishedAt = null,
            duration = 43.minutes,
            mediaUrl = watch,
        ),
        PlayHandle.Video(watch),
    )

    private val threeFilms = listOf(
        film("18", 360, 190_000_000),
        film("91", 144, 60_000_000),
        film("37", 1080, 1_050_000_000),
    )

    private class ATeeThatFails(private val offers: Boolean) : StreamTee {
        override fun canTee(itemId: String) = offers
        override suspend fun complete(itemId: String, target: File, mayFetch: () -> Boolean, progress: TeeProgress) =
            TeeOutcome.Failed("the player has gone")
    }

    private inner class Phone(
        site: AMadeUpSite,
        languages: List<String> = emptyList(),
        teeOffers: Boolean = false,
        atHome: HomeCopy? = null,
        http: DownloadStrategy = HttpDownloadStrategy(OkHttpClient()),
    ) {
        val folder: File = temp.newFolder()
        private val manager = DefaultDownloadManager(
            folder,
            JsonDownloadStore(File(temp.newFolder(), "downloads.json")),
            phoneDownloadRoutes(
                atHome = { atHome },
                http = http,
                tee = ATeeThatFails(teeOffers),
                onItsOwn = videoAndPodcastDownloads(
                    engine = site,
                    preferredAudioLanguages = { languages },
                    resolver = VideoResolver(site, SkipSegmentSource { emptyList() }),
                    transferClient = OkHttpClient(),
                    sabr = SabrRoute.NONE,
                ),
            ),
            scope,
            tellTooBig = told::add,
        )

        fun fetch(origin: DownloadOrigin = DownloadOrigin.AUTOMATIC): DownloadState = runBlocking {
            withDownloadOrigin(origin) { manager.download(talk, audioOnly = true) }
            ended()
        }

        fun tapTryAgain(): DownloadState = runBlocking {
            manager.retry(talk.item.id)
            ended()
        }

        fun tryAllAgain(): DownloadState = runBlocking {
            manager.retryAll(listOf(talk.item.id))
            ended()
        }

        private suspend fun ended(): DownloadState = withTimeout(WAIT_MS) {
            manager.observeDownloads().first { all ->
                all[talk.item.id].let { it is DownloadState.Downloaded || it is DownloadState.Failed }
            }.getValue(talk.item.id)
        }

        fun mediaKept(): List<File> = folder.walk().filter { it.isFile && !it.name.startsWith(ITS_OWN_FILES) }.toList()
    }

    private fun assertIsTheSignedInSound(state: DownloadState) {
        assertTrue("ended as $state", state is DownloadState.Downloaded && state.audioOnly)
        assertArrayEquals(soundBytes, File((state as DownloadState.Downloaded).localPath).readBytes())
    }

    private fun saidOfTheFile(): String =
        Breadcrumbs.snapshot().map { it.message }.last { "made-up fetches" in it }

    @Test
    fun `where yt-dlp has only films, the sound comes from the signed-in route and no film is begun`() {
        val site = AMadeUpSite(threeFilms, signedInSound)

        assertIsTheSignedInSound(Phone(site).fetch())

        assertEquals("a film was fetched", 0L, site.sent.get())
        val said = saidOfTheFile()
        assertTrue(said, "sound by itself, format 251, webm, ${soundBytes.size} bytes" in said)
        assertTrue(said, "by the app's own signed-in route" in said)
        assertTrue(said, "passed over: 🎧 yt-dlp says there is no sound by itself (it was offered 0 sound(s)" in said)
        assertTrue(said, "3 film(s) with sound" in said)
    }

    @Test
    fun `where nobody has the sound by itself, the smallest film is fetched and never the best`() {
        val site = AMadeUpSite(threeFilms)

        val state = Phone(site).fetch()

        assertTrue("ended as $state", state is DownloadState.Downloaded && state.audioOnly)
        assertEquals(listOf("91"), site.fetched.map { it.id })
        assertTrue(saidOfTheFile(), "a film with its sound, format 91, mp4, avc1, mp4a, 144p" in saidOfTheFile())
    }

    @Test
    fun `a site of one small file still gives that file`() {
        val site = AMadeUpSite(listOf(film("only", 720, 90_000_000)))

        val state = Phone(site).fetch(DownloadOrigin.HAND)

        assertTrue("ended as $state", state is DownloadState.Downloaded)
        assertEquals(listOf("only"), site.fetched.map { it.id })
        assertEquals(emptyList<TooBigForItsSound>(), told)
    }

    @Test
    fun `where even the smallest film is far too big, the app does not fetch it by itself and says so`() {
        val site = AMadeUpSite(listOf(film("37", 1080, 1_050_000_000)))
        val phone = Phone(site)

        val state = phone.fetch()

        assertEquals(DownloadFailureCause.TOO_BIG_FOR_SOUND, (state as DownloadState.Failed).cause)
        assertTrue(state.reason, formatBytes(1_050_000_000) in state.reason)
        assertEquals("bytes of the film were kept", emptyList<File>(), phone.mediaKept())
        assertTrue("it went on: ${site.sent.get()}", site.sent.get() < 1_050_000_000)
        assertEquals("nobody is there to be told", emptyList<TooBigForItsSound>(), told)
    }

    @Test
    fun `a tap on fetch it anyway fetches it, with its size told once, and try all again does not`() {
        val site = AMadeUpSite(listOf(film("37", 1080, 1_050_000_000)))
        val phone = Phone(site)
        phone.fetch()

        val again = phone.tryAllAgain()
        assertEquals(DownloadFailureCause.TOO_BIG_FOR_SOUND, (again as DownloadState.Failed).cause)
        assertEquals(emptyList<String?>(), site.fetched.map { it.id })

        val tapped = phone.tapTryAgain()
        assertTrue("ended as $tapped", tapped is DownloadState.Downloaded)
        assertEquals(listOf(1_050_000_000L), told.map { it.bytes })
    }

    @Test
    fun `a film whose size is only known as it comes is stopped as soon as it is too big`() {
        val site = AMadeUpSite(listOf(film("37", 1080, 1_050_000_000)), saysTheSize = false)
        val phone = Phone(site)

        val state = phone.fetch()

        assertEquals(DownloadFailureCause.TOO_BIG_FOR_SOUND, (state as DownloadState.Failed).cause)
        assertTrue("it went on: ${site.sent.get()}", site.sent.get() < 1_050_000_000)
        assertEquals(emptyList<File>(), phone.mediaKept())
    }

    @Test
    fun `whatever a route picks, a film fetched by itself for its sound is stopped and the next route is asked`() {
        val site = AMadeUpSite(threeFilms, signedInSound, heedsTheSelector = false)

        assertIsTheSignedInSound(Phone(site).fetch())

        assertEquals("the film was fetched whole", emptyList<String?>(), site.fetched.map { it.id })
        assertTrue(saidOfTheFile(), "passed over: 🎬 There was only the whole film" in saidOfTheFile())
    }

    @Test
    fun `your language is taken when there is one, and any other sound before a film when there is not`() {
        val german = sound("251-de", "de", kbps = 160)
        val both = AMadeUpSite(threeFilms + german + sound("251-en", "en"))
        Phone(both, languages = listOf("en-GB")).fetch()
        assertEquals(listOf("251-en"), both.fetched.map { it.id })

        val onlyGerman = AMadeUpSite(threeFilms + german)
        Phone(onlyGerman, languages = listOf("en-GB")).fetch()
        assertEquals(listOf("251-de"), onlyGerman.fetched.map { it.id })
    }

    @Test
    fun `when the bytes of the playing stream cannot be used, the sound is still fetched and not a film`() {
        val site = AMadeUpSite(threeFilms, signedInSound)

        assertIsTheSignedInSound(Phone(site, teeOffers = true).fetch())

        assertEquals("a film was fetched", 0L, site.sent.get())
    }

    @Test
    fun `a whole film at home is not copied by itself for its sound`() {
        val site = AMadeUpSite(threeFilms, signedInSound)
        val home = HomeCopy(HttpUrl.of("https://home.test/film"), audioOnly = false, height = 1080)
        val aBigFilm = DownloadStrategy { _, target, _ ->
            flowOf(DownloadState.Downloading(1, 1_050_000_000), DownloadState.Downloaded(target.absolutePath))
        }

        assertIsTheSignedInSound(Phone(site, atHome = home, http = aBigFilm).fetch())
    }

    private companion object {
        const val WAIT_MS = 30_000L
        const val ITS_OWN_FILES = "download-"
    }
}
