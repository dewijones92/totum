package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

/** The real lookup and the real maker of the parts with a made-up page, a stand-in decoder and a stand-in player. */
@OptIn(ExperimentalCoroutinesApi::class)
class SongVolumesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val tinBoat = requireNotNull(KaraokeSongId.parse("tin-boat"))
    private val id = KaraokeIds.id(tinBoat)
    private val woolLamp = requireNotNull(KaraokeSongId.parse("wool-lamp"))
    private val quiet = TrackVolumes(voice = 0.4f, piano = 1f, guide = 0f)

    private inner class Player : SongPlayer {
        override val playing = MutableStateFlow<MediaItemId?>(null)
        val offered = mutableMapOf<MediaItemId, File>()
        private var fromParts: MediaItemId? = null
        var loud: TrackVolumes? = null
        var startedAgain = 0
        var lookUp: suspend (MediaItemId) -> Unit = {}

        override fun offer(item: MediaItemId, file: File?) {
            if (file == null) offered -= item else offered[item] = file
        }

        override fun playsParts(item: MediaItemId) = fromParts == item

        override fun setVolumes(volumes: TrackVolumes) {
            loud = volumes
        }

        override suspend fun startAgain(item: MediaItemId) {
            if (playing.value != item) return
            startedAgain++
            lookUp(item)
            begin(item)
        }

        /** Like the real one, which looks at what is offered when it makes the source. */
        fun begin(item: MediaItemId) {
            fromParts = item.takeIf { it in offered }
        }
    }

    private inner class Rig(private val test: TestScope) {
        val player = Player()
        var silent = false
        val karaoke = Karaoke(
            InMemoryKaraokeChoices(KaraokeSettings(address = "https://songs.example/sing/")),
            { address ->
                when {
                    silent -> FetchResult.Failure("no answer", httpStatus = null)
                    address.value.endsWith("index.json") -> FetchResult.Success(INDEX)
                    else -> FetchResult.Success(SONG)
                }
            },
        )
        private val routes = mutableMapOf<KaraokeSongId, PlayRoute.KaraokeStream>()
        val operations = Operations()
        var metered = false
        var gone = false
        var gate: CompletableDeferred<Unit>? = null
        private val asked = AtomicInteger()
        val fetched: Int get() = asked.get()

        /** A decoder that is at work does not stop for a cancel. */
        @Volatile var decoder = CountDownLatch(0)
        val decoding = AtomicInteger()

        /** The file of the page that was given out last. */
        var file = ""
        val volumes = SongVolumes(
            karaoke,
            SongTracksMaker(folder.root, ".wav", ::fetch, ::decode, room = { Long.MAX_VALUE }),
            player,
            operations,
            metered = { metered },
            label = "the parts",
        )

        init {
            player.lookUp = { lookUp(requireNotNull(KaraokeIds.parse(it))) }
            volumes.start(test.backgroundScope)
            test.runCurrent()
        }

        private suspend fun fetch(address: HttpUrl): ByteArray? {
            asked.incrementAndGet()
            gate?.await()
            return if (gone) null else address.value.toByteArray()
        }

        private fun decode(bytes: ByteArray): DecodedSound {
            decoding.incrementAndGet()
            decoder.await()
            val channels = if ("piano" in bytes.decodeToString()) 2 else 1
            return DecodedSound(ShortArray(SAMPLES * channels) { 9 }, channels, RATE)
        }

        private suspend fun lookUp(song: KaraokeSongId) {
            val found = karaoke.lookUp(routes.getOrPut(song) { requireNotNull(routeTo(karaoke, song)) }) ?: return
            file = found.playable.item.mediaUrl?.value.orEmpty().substringAfter("/songs/")
        }

        suspend fun play(song: KaraokeSongId = tinBoat) {
            player.playing.value = null
            settle()
            lookUp(song)
            volumes.beforeItStarts(song)
            player.begin(KaraokeIds.id(song))
            player.playing.value = KaraokeIds.id(song)
            settle()
        }

        /** One finger on a slider, from its first step to where it is taken off. */
        fun turn(vararg steps: TrackVolumes?) {
            steps.forEach(volumes::set)
            volumes.letGo(tinBoat, test.backgroundScope)
            settle()
        }

        fun look() {
            volumes.lookAt(tinBoat, test.backgroundScope)
            settle()
        }

        /** The parts are written on another thread, so this waits for real work and not only for the test's clock. */
        fun await(what: String, there: () -> Boolean) {
            val until = System.nanoTime() + 10.seconds.inWholeNanoseconds
            while (!there()) {
                assertTrue("$what did not come: ${volumes.states.value}", System.nanoTime() < until)
                settle()
            }
        }

        fun settle() = repeat(5) {
            Thread.sleep(2)
            test.runCurrent()
        }

        fun pause() {
            player.playing.value = null
            settle()
        }

        fun goOn() {
            player.playing.value = id
            settle()
        }

        fun pauseAndGoOn() {
            pause()
            goOn()
        }
    }

    private suspend fun routeTo(karaoke: Karaoke, song: KaraokeSongId) =
        karaoke.songs().orNull()?.single { it.id == song }?.toPlayable()?.let {
            PlayRoute.KaraokeStream(it, song, soundOnly = false)
        }

    private fun voice(volume: Float) = TrackVolumes.AS_ON_THE_PAGE.copy(voice = volume)

    private fun rig(body: suspend TestScope.(Rig) -> Unit) = runTest { body(Rig(this)) }

    @Test
    fun `nobody who leaves the volumes alone fetches a part`() = rig { rig ->
        rig.play()

        assertEquals(0, rig.fetched)
        assertEquals(TrackVolumes.AS_ON_THE_PAGE, rig.player.loud)
        assertFalse(rig.player.playsParts(id))
    }

    @Test
    fun `whoever looks at the volumes gets the parts, and the song goes on with them`() = rig { rig ->
        rig.metered = true
        rig.play()
        rig.gate = CompletableDeferred()
        rig.look()
        rig.await("the first question") { rig.fetched > 0 }
        assertEquals(PartsState.Coming(0f), rig.volumes.states.value[tinBoat])
        assertEquals("the page's own mix plays meanwhile", 0, rig.player.startedAgain)

        rig.gate?.complete(Unit)
        rig.await("the parts") { rig.player.playsParts(id) }

        assertEquals(PartsState.Here, rig.volumes.states.value[tinBoat])
        assertTrue(rig.player.playsParts(id))
        assertEquals(1, rig.player.startedAgain)
        rig.volumes.set(quiet)
        runCurrent()
        assertEquals(quiet, rig.player.loud)
        assertEquals("a volume needs no new start", 1, rig.player.startedAgain)
    }

    @Test
    fun `a changed volume counts for the next song too, but not over mobile data`() = rig { rig ->
        rig.volumes.set(quiet)
        rig.metered = true
        rig.play()
        assertEquals(0, rig.fetched)

        rig.metered = false
        rig.play()
        rig.await("the parts") { rig.player.playsParts(id) }
    }

    @Test
    fun `parts that are here already play from the first moment and are not fetched again`() = rig { rig ->
        rig.volumes.set(quiet)
        rig.play()
        rig.await("the parts") { rig.player.playsParts(id) }
        val before = rig.fetched to rig.player.startedAgain

        rig.play()

        assertTrue(rig.player.playsParts(id))
        assertEquals(before, rig.fetched to rig.player.startedAgain)
    }

    @Test
    fun `parts that do not come are told, and only a person asks again`() = rig { rig ->
        rig.volumes.set(quiet)
        rig.gone = true
        rig.play()
        val failed = PartsState.Failed(TracksProblem.NOT_FETCHED)
        rig.await("the refusal") { rig.volumes.states.value[tinBoat] == failed }
        val asked = rig.fetched
        rig.pauseAndGoOn()
        assertEquals("a pause asks again", asked, rig.fetched)

        rig.gone = false
        rig.look()
        rig.await("the parts") { rig.player.playsParts(id) }
    }

    @Test
    fun `Cancel on the strip stops it, and it does not begin again by itself`() = rig { rig ->
        rig.volumes.set(quiet)
        rig.gate = CompletableDeferred()
        rig.play()
        rig.await("the first question") { rig.fetched > 0 }
        rig.operations.cancel(rig.operations.running.value.single().id)
        rig.await("the stop") { rig.volumes.states.value[tinBoat] == PartsState.Stopped }
        val asked = rig.fetched

        rig.pauseAndGoOn()

        assertEquals(asked, rig.fetched)
        assertNull(rig.player.offered[id])
    }

    @Test
    fun `Try again at once after Cancel waits for the end of the one before, and is told at once`() = rig { rig ->
        rig.play()
        rig.decoder = CountDownLatch(1)
        rig.look()
        rig.await("the decoder") { rig.decoding.get() == 1 }
        val said = mutableListOf<PartsState?>()

        rig.operations.cancel(rig.operations.running.value.single().id)
        rig.look()
        assertEquals(PartsState.Coming(0f), rig.volumes.states.value[tinBoat])
        backgroundScope.launch { rig.volumes.states.collect { said += it[tinBoat] } }
        rig.settle()
        assertEquals("the second one is at work beside the first", 1, rig.decoding.get())
        rig.decoder.countDown()
        rig.await("the parts") { rig.player.playsParts(id) }

        assertEquals(PartsState.Here, rig.volumes.states.value[tinBoat])
        assertFalse("$said", said.any { it is PartsState.Failed || it is PartsState.Stopped })
        assertTrue(rig.player.offered.getValue(id).isFile)
    }

    @Test
    fun `volumes that were looked at in a pause are heard when the song goes on`() = rig { rig ->
        rig.play()
        rig.pause()
        rig.look()
        rig.await("the parts") { rig.volumes.states.value[tinBoat] == PartsState.Here }
        assertFalse(rig.player.playsParts(id))

        rig.goOn()
        rig.await("the new start") { rig.player.playsParts(id) }

        rig.volumes.set(quiet)
        rig.settle()
        assertEquals(quiet, rig.player.loud)
        assertEquals(1, rig.player.startedAgain)
    }

    @Test
    fun `parts that arrive in a pause are heard when the song goes on`() = rig { rig ->
        rig.play()
        rig.gate = CompletableDeferred()
        rig.look()
        rig.await("the first question") { rig.fetched > 0 }
        rig.pause()
        rig.gate?.complete(Unit)
        rig.await("the parts") { rig.volumes.states.value[tinBoat] == PartsState.Here }
        assertEquals(0, rig.player.startedAgain)

        rig.goOn()

        rig.await("the new start") { rig.player.playsParts(id) }
    }

    @Test
    fun `a volume that is changed while the page's mix plays brings the parts`() = rig { rig ->
        rig.play()
        assertEquals(0, rig.fetched)

        rig.volumes.set(quiet)

        rig.await("the parts") { rig.player.playsParts(id) }
    }

    @Test
    fun `the singer switched off is the voice at 0, and comes back as loud as it was`() = rig { rig ->
        rig.turn(quiet)
        rig.turn(quiet.copy(voice = 0f))
        assertEquals(Singer.OFF, rig.karaoke.settings.value.singer)
        assertEquals(0f, rig.karaoke.settings.value.heard.voice)

        rig.karaoke.setSinger(Singer.ON)
        assertEquals(quiet, rig.karaoke.settings.value.heard)

        rig.karaoke.setSinger(Singer.OFF)
        rig.turn(null)
        assertEquals(TrackVolumes.AS_ON_THE_PAGE, rig.karaoke.settings.value.heard)
    }

    @Test
    fun `a slider that is pulled down to 0 step by step keeps how loud the singer was before`() = rig { rig ->
        rig.turn(voice(0.6f), voice(0.2f), voice(0.02f), voice(0f))
        rig.karaoke.setSinger(Singer.ON)
        assertEquals(1f, rig.karaoke.settings.value.heard.voice)

        rig.turn(voice(0.5f))
        rig.turn(voice(0.3f), voice(0f), voice(0.1f), voice(0f))
        rig.turn(voice(0.05f), voice(0f))
        rig.karaoke.setSinger(Singer.ON)
        assertEquals("a second pull from 0 changes nothing", 0.5f, rig.karaoke.settings.value.heard.voice)
    }

    @Test
    fun `without the parts the singer at 0 brings the page's file without a singer, and the reset the other`() =
        rig { rig ->
            rig.gone = true
            rig.play()
            rig.look()
            rig.await("the refusal") { rig.volumes.states.value[tinBoat] is PartsState.Failed }
            assertEquals("r7/with.mp4" to 0, rig.file to rig.player.startedAgain)

            rig.turn(voice(0.5f))
            assertEquals("the page has no file for half a singer", 0, rig.player.startedAgain)
            rig.turn(voice(0.2f), voice(0f))
            assertEquals("r7/without.mp4" to 1, rig.file to rig.player.startedAgain)

            rig.pause()
            rig.turn(null)
            assertEquals("it is paused", 1, rig.player.startedAgain)
            rig.goOn()
            assertEquals("r7/with.mp4" to 2, rig.file to rig.player.startedAgain)
        }

    @Test
    fun `a page that does not answer is asked once for each choice, however often the song has to load`() =
        rig { rig ->
            rig.gone = true
            rig.play()
            rig.look()
            rig.await("the refusal") { rig.volumes.states.value[tinBoat] is PartsState.Failed }
            rig.silent = true

            rig.turn(voice(0f))
            repeat(3) { rig.pauseAndGoOn() }
            assertEquals("r7/with.mp4" to 1, rig.file to rig.player.startedAgain)
            assertEquals("it plays on", id, rig.player.playing.value)

            rig.silent = false
            rig.turn(null)
            assertEquals("the file with the singer plays already", 1, rig.player.startedAgain)
            rig.turn(voice(0f))
            assertEquals("a new choice asks again", "r7/without.mp4" to 2, rig.file to rig.player.startedAgain)
        }

    @Test
    fun `a singer turned to 0 while the parts are fetched is gone when they do not come`() = rig { rig ->
        rig.play()
        rig.gate = CompletableDeferred()
        rig.gone = true
        rig.look()
        rig.await("the first question") { rig.fetched > 0 }
        rig.turn(voice(0f))
        assertEquals("the parts can still come", 0, rig.player.startedAgain)

        rig.gate?.complete(Unit)

        rig.await("the other file") { rig.file == "r7/without.mp4" }
        assertEquals(1, rig.player.startedAgain)
    }

    @Test
    fun `parts that a person cancelled do not come by themselves after another song either`() = rig { rig ->
        rig.volumes.set(quiet)
        rig.gate = CompletableDeferred()
        rig.play()
        rig.await("the first question") { rig.fetched > 0 }
        rig.operations.cancel(rig.operations.running.value.single().id)
        rig.await("the stop") { rig.volumes.states.value[tinBoat] == PartsState.Stopped }
        rig.gate = null
        rig.play(woolLamp)
        rig.await("the parts of the other") { rig.player.playsParts(KaraokeIds.id(woolLamp)) }
        val asked = rig.fetched

        rig.play()

        assertEquals(asked, rig.fetched)
        assertEquals(PartsState.Stopped, rig.volumes.states.value[tinBoat])
    }

    @Test
    fun `parts that made room for another song's may come by themselves the next time`() = rig { rig ->
        rig.volumes.set(quiet)
        rig.gate = CompletableDeferred()
        rig.play()
        rig.await("the first question") { rig.fetched > 0 }

        rig.play(woolLamp)
        assertNull(rig.volumes.states.value[tinBoat])
        rig.gate = null
        rig.play()

        rig.await("the parts") { rig.player.playsParts(id) }
    }

    private companion object {
        const val RATE = 8_000
        const val SAMPLES = 900

        const val INDEX = """{"format":1,"songs":[{"id":"tin-boat","title":{"zh":"錫船","en":"Tin boat"},
            "credit":{"zh":"無名","en":"Nobody"},"seconds":60,"picture":"r7/a.jpg","data":"r7/a.json"},
            {"id":"wool-lamp","title":{"zh":"毛燈","en":"Wool lamp"},
            "credit":{"zh":"無名","en":"Nobody"},"seconds":60,"picture":"r8/a.jpg","data":"r8/a.json"}]}"""

        fun part(name: String, channels: Int) = """{"content":"$name","speed":"normal","key":"original",
            "type":"audio/mpeg","samples":$SAMPLES,"sampleRate":$RATE,"channels":$channels,"cutAtStart":0,
            "pieces":[{"address":"$name.mp3","from":0,"samples":$SAMPLES}]}"""

        fun film(content: String, address: String) = """{"address":"$address","bytes":9,"type":"video/mp4",
            "seconds":60,"kind":"film","content":"$content","speed":"normal","key":"original"}"""

        val SONG = """{"format":1,"files":[${film("withSinger", "with.mp4")},
            ${film("withoutSinger", "without.mp4")}],
            "tracks":[${part("voice", 1)},${part("piano", 2)},${part("guide", 1)}]}"""
    }
}
