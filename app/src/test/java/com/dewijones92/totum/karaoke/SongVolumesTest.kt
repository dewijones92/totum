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
    private val quiet = TrackVolumes(voice = 0.4f, piano = 1f, guide = 0f)

    private inner class Player : SongPlayer {
        override val playing = MutableStateFlow<MediaItemId?>(null)
        val offered = mutableMapOf<MediaItemId, File>()
        private var fromParts: MediaItemId? = null
        var loud: TrackVolumes? = null
        var startedAgain = 0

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
            begin(item)
        }

        /** Like the real one, which looks at what is offered when it makes the source. */
        fun begin(item: MediaItemId) {
            fromParts = item.takeIf { it in offered }
        }
    }

    private inner class Rig(private val test: TestScope) {
        val player = Player()
        val karaoke = Karaoke(
            InMemoryKaraokeChoices(KaraokeSettings(address = "https://songs.example/sing/")),
            { address -> FetchResult.Success(if (address.value.endsWith("index.json")) INDEX else SONG) },
        )
        val operations = Operations()
        var metered = false
        var gone = false
        var gate: CompletableDeferred<Unit>? = null
        private val asked = AtomicInteger()
        val fetched: Int get() = asked.get()

        /** A decoder that is at work does not stop for a cancel. */
        @Volatile var decoder = CountDownLatch(0)
        val decoding = AtomicInteger()
        val volumes = SongVolumes(
            karaoke,
            SongTracksMaker(folder.root, ".wav", ::fetch, ::decode, room = { Long.MAX_VALUE }),
            player,
            operations,
            metered = { metered },
            label = "the parts",
        )

        init {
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

        suspend fun play() {
            player.playing.value = null
            settle()
            karaoke.lookUp(requireNotNull(routeTo(karaoke)))
            volumes.beforeItStarts(tinBoat)
            player.begin(id)
            player.playing.value = id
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

    private suspend fun routeTo(karaoke: Karaoke) = karaoke.songs().orNull()?.single()?.toPlayable()?.let {
        PlayRoute.KaraokeStream(it, tinBoat, soundOnly = false)
    }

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
        rig.volumes.set(quiet)
        rig.volumes.set(quiet.copy(voice = 0f))
        assertEquals(Singer.OFF, rig.karaoke.settings.value.singer)
        assertEquals(0f, rig.karaoke.settings.value.heard.voice)

        rig.karaoke.setSinger(Singer.ON)
        assertEquals(quiet, rig.karaoke.settings.value.heard)

        rig.karaoke.setSinger(Singer.OFF)
        rig.volumes.set(null)
        assertEquals(TrackVolumes.AS_ON_THE_PAGE, rig.karaoke.settings.value.heard)
    }

    private companion object {
        const val RATE = 8_000
        const val SAMPLES = 900

        const val INDEX = """{"format":1,"songs":[{"id":"tin-boat","title":{"zh":"錫船","en":"Tin boat"},
            "credit":{"zh":"無名","en":"Nobody"},"seconds":60,"picture":"r7/a.jpg","data":"r7/a.json"}]}"""

        fun part(name: String, channels: Int) = """{"content":"$name","speed":"normal","key":"original",
            "type":"audio/mpeg","samples":$SAMPLES,"sampleRate":$RATE,"channels":$channels,"cutAtStart":0,
            "pieces":[{"address":"$name.mp3","from":0,"samples":$SAMPLES}]}"""

        val SONG = """{"format":1,"files":[{"address":"a.mp4","bytes":9,"type":"video/mp4","seconds":60,"kind":"film",
            "content":"withSinger","speed":"normal","key":"original"}],
            "tracks":[${part("voice", 1)},${part("piano", 2)},${part("guide", 1)}]}"""
    }
}
