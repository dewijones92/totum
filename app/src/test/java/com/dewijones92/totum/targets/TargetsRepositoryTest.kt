package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.targets.HandedResolve
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.data.targets.PhoneFiles
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPlays
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.SoundSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass")
class TargetsRepositoryTest {

    private class FakeApi : TargetsApi {
        var answer: HomeAnswer<TargetsAnswer> = HomeAnswer.Ok(TargetsAnswer(emptyList()))
        val queued = mutableListOf<Pair<String, TargetQueueRequest>>()
        val controlled = mutableListOf<Pair<String, TargetControl>>()
        var queueAnswer: HomeAnswer<TargetState>? = null
        var controlAnswer: HomeAnswer<TargetState>? = null
        var reads = 0
        val readAnswers = ArrayDeque<HomeAnswer<TargetsAnswer>>()
        val holds = ArrayDeque<CompletableDeferred<Unit>>()

        override suspend fun targets(): HomeAnswer<TargetsAnswer> {
            reads++
            val mine = readAnswers.removeFirstOrNull() ?: answer
            holds.removeFirstOrNull()?.await()
            return mine
        }

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            queued += id to request
            return queueAnswer ?: HomeAnswer.Ok(
                TargetState(
                    Target(id, id, TargetKind.TV),
                    entries = request.items.map { TargetEntry(it) },
                    at = 0,
                    playing = true,
                ),
            )
        }

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controlled += id to control
            return controlAnswer ?: HomeAnswer.Ok(TargetState(Target(id, id, TargetKind.TV)))
        }
    }

    private data class Replayed(val items: List<String>, val mode: QueueMode)

    private val api = FakeApi()
    private val colours = InMemoryTargetColours()
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val operations = Operations()
    private val ended = mutableListOf<Ended>()
    private val playedHere = mutableListOf<Replayed>()
    private val playOn = InMemoryPlayOn()
    private var unmetered = true

    private class FakePhoneFiles : PhoneFileSharing {
        var onHome: Boolean? = true
        var address: String? = "http://192.168.1.20:8890/p/0123456789abcdef/media.mp4"
        val shared = mutableListOf<String>()

        override suspend fun onHomeWifi(): Boolean? = onHome

        override suspend fun share(path: String): String? {
            shared += path
            return address
        }
    }

    private val phoneFiles = FakePhoneFiles()
    private val repository = TargetsRepository(
        api,
        { Requester("me", "My phone") },
        colours,
        scope,
        operations,
        playHere = { items, mode, _, _ -> playedHere += Replayed(items.map { it.item.id.value }, mode) },
        words = FakeWords,
        sleepFade = { fade },
        playOn = playOn,
        unmetered = { unmetered },
        resumePointMs = { id -> resumePoints[id.value] },
        handOver = { item -> HandedResolve(item.item.id.value, "stored-lookup") },
        phoneFiles = phoneFiles,
        playLog = { item, on, _ -> recorded += item.item.id.value to on },
        karaoke = KaraokeOnDevices(
            { karaokePage.takeIf { hasThePage } },
            { id -> tinBoat.takeIf { it.item.id == id } },
        ),
        soundOnly = SoundOnlyQuestion { toldOnlySound += it.label }.apply { isSeen = true },
    )
    private val toldOnlySound = mutableListOf<String>()
    private var hasThePage = true
    private val karaokePage = KaraokePageAsk("https://songs.example/sing", singer = false)
    private val tinBoat =
        PlayableItem(item("karaoke:tin-boat").item, PlayHandle.Karaoke(KaraokeSongId.parse("tin-boat")!!))
    private val recorded = mutableListOf<Pair<String, PlayedOn>>()
    private val resumePoints = mutableMapOf<String, Long>()
    private var fade = 20.seconds

    private object FakeWords : TargetWords {
        val kindsAsked = mutableListOf<TargetKind>()

        override fun trouble(label: String, trouble: TargetTrouble, title: String?, kind: TargetKind): String {
            kindsAsked += kind
            return "${trouble.kind} on $label for ${title ?: "nothing"}: ${trouble.reason}"
        }

        override fun signInAgain() = "SIGN IN AGAIN"

        override fun switchOffNotChanged(label: String) = "SWITCH OFF NOT CHANGED on $label"
    }

    init {
        scope.launch { operations.ended.collect { ended += it } }
    }

    private val tv = TargetState(Target("lg-tv", "LG TV", TargetKind.TV))
    private val bar = TargetState(Target("bar", "Soundbar"))

    private fun item(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Episode $id", publishedAt = null, duration = null),
        PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$id.mp3")),
    )

    @Test
    fun `what the Pi lists is shown, each target is painted from its name, and nothing is saved that no one chose`() =
        runTest {
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))

            repository.refresh("test")

            assertEquals(listOf("lg-tv", "bar"), repository.targets.value.map { it.target.id })
            val painted = repository.colours.value
            assertEquals(TargetColours.forName("LG TV"), painted.getValue("lg-tv"))
            assertEquals(TargetColours.forName("Soundbar"), painted.getValue("bar"))
            assertNotEquals(painted.getValue("lg-tv"), painted.getValue("bar"))
            assertEquals(TargetColours.PHONE, painted.getValue(TargetColours.PHONE_ID))
            assertEquals(emptyMap<String, Long>(), colours.load())
        }

    @Test
    fun `an older slow read that arrives after a newer one never overwrites it`() = runTest {
        val slow = CompletableDeferred<Unit>()
        api.holds += slow
        api.readAnswers += HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        api.readAnswers += HomeAnswer.Ok(TargetsAnswer(listOf(bar)))
        scope.launch { repository.refresh("older, slow") }

        repository.refresh("newer, quick")
        assertEquals(listOf("bar"), repository.targets.value.map { it.target.id })
        slow.complete(Unit)
        scope.advanceUntilIdle()

        assertEquals(listOf("bar"), repository.targets.value.map { it.target.id })
    }

    @Test
    fun `an older read that failed after a newer one succeeded does not count as a failure`() = runTest {
        val slow = CompletableDeferred<Unit>()
        api.holds += slow
        api.readAnswers += HomeAnswer.No("❌ The home server didn't answer")
        api.readAnswers += HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        scope.launch { repository.refresh("older, slow") }

        repository.refresh("newer, quick")
        slow.complete(Unit)
        scope.advanceUntilIdle()

        assertNull(repository.problem.value)
        assertEquals(listOf("lg-tv"), repository.targets.value.map { it.target.id })
    }

    @Test
    fun `a read started before a command and answered after it does not undo the command's answer`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("first")
        val slow = CompletableDeferred<Unit>()
        api.holds += slow
        scope.launch { repository.refresh("slow read, sent before the command") }

        repository.queue("lg-tv", TargetQueueRequest(listOf(item("a").toBackup()), QueueMode.REPLACE))
        assertTrue(repository.targets.value.first { it.target.id == "lg-tv" }.playing)
        slow.complete(Unit)
        scope.advanceUntilIdle()

        assertTrue(repository.targets.value.first { it.target.id == "lg-tv" }.playing)
        assertEquals(listOf("lg-tv", "bar"), repository.targets.value.map { it.target.id })
    }

    @Test
    fun `a failed read keeps what was shown and says why`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("first")

        api.answer = HomeAnswer.No("❌ The home server didn't answer")
        repository.refresh("second")

        assertEquals(listOf("lg-tv"), repository.targets.value.map { it.target.id })
        assertEquals("❌ The home server didn't answer", repository.problem.value)
    }

    @Test
    fun `nothing is redirected while the phone is the one being looked at`() = runTest {
        val taken = repository.take(listOf(item("a")), QueueMode.PLAY, null, null)

        assertFalse(taken)
        assertTrue(api.queued.isEmpty())
    }

    @Test
    fun `while a target is selected the items go there, from this phone, as asked`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        val taken = repository.take(
            listOf(item("a"), item("b")),
            QueueMode.PLAY,
            QueueGroup("shuffle:bluey", "Bluey"),
            MediaItemId("b"),
        )

        assertTrue(taken)
        val (id, request) = api.queued.single()
        assertEquals("lg-tv", id)
        assertEquals(listOf("a", "b"), request.items.map { it.itemId })
        assertEquals(QueueMode.PLAY, request.mode)
        assertEquals("Bluey", request.groupTitle)
        assertEquals("b", request.startItemId)
        assertEquals(Requester("me", "My phone"), request.from)
        assertEquals(item("a").toBackup(), request.items.first())
    }

    private val far = TargetState(
        Target("far", "A test TV", TargetKind.TV, fromAnywhere = true, soundOnly = true),
    )

    private fun film(id: String) = PlayableItem(
        item(id).item,
        PlayHandle.Video(HttpUrl.of("https://example.com/watch/$id")),
    )

    @Test
    fun `a film is sent to a TV that gets only sound once the person has read that, and a song at once`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(far)))
        repository.refresh("test")
        repository.select("far")

        assertTrue(repository.take(listOf(film("a-film")), QueueMode.PLAY, null, null))
        val leave = repository.soundOnly.ask.value!!
        assertEquals("nothing is sent before the answer", 0, api.queued.size)
        repository.soundOnly.answer(leave, soundIsEnough = false)
        assertEquals("and nothing after a no", 0, api.queued.size)

        repository.take(listOf(film("a-film")), QueueMode.PLAY, null, null)
        val play = repository.soundOnly.ask.value!!
        repository.soundOnly.answer(play, soundIsEnough = true)
        repository.soundOnly.answer(play, soundIsEnough = true)
        assertEquals("sent once", listOf("a-film"), api.queued.map { it.second.items.single().itemId })

        repository.take(listOf(item("a-podcast")), QueueMode.PLAY, null, null)
        assertNull(repository.soundOnly.ask.value)
        assertEquals("a-podcast", api.queued.last().second.items.single().itemId)
        assertEquals("who was asked is not told again", emptyList<String>(), toldOnlySound)
    }

    private fun playsOnTheFarTv() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(far)))
        repository.refresh("test")
        repository.select("far")
    }

    @Test
    fun `a film anywhere in what is to play is asked about, and all of it can play from this phone instead`() {
        playsOnTheFarTv()
        val chosen = listOf(item("a-song"), item("b-song"), film("a-film"))
        val group = QueueGroup("shuffle:tin-boat", "Tin boat")

        repository.take(chosen, QueueMode.PLAY, group, MediaItemId("b-song"))

        val ask = repository.soundOnly.ask.value!!
        assertEquals(0, api.queued.size)
        assertEquals(chosen, ask.run!!.items)
        assertEquals(group, ask.run!!.group)
        assertEquals("b-song", ask.start.item.id.value)
        assertTrue("it is known by the item on its way", ask.run!!.start === ask.start)
    }

    @Test
    fun `what waits in the queue, and what is chosen with no page to ask on, is sent at once and told`() {
        playsOnTheFarTv()
        api.queueAnswer = HomeAnswer.Ok(far)

        repository.take(listOf(film("next")), QueueMode.NEXT, null, null)
        repository.take(listOf(item("a-podcast"), film("later")), QueueMode.END, null, null)
        assertEquals(listOf("A test TV", "A test TV"), toldOnlySound)
        repository.soundOnly.isSeen = false
        repository.take(listOf(film("from-a-tile")), QueueMode.PLAY, null, null)

        assertNull(repository.soundOnly.ask.value)
        assertEquals(listOf("next", "later", "from-a-tile"), api.queued.map { it.second.items.last().itemId })
        assertEquals(3, toldOnlySound.size)
        repository.take(listOf(item("a-podcast")), QueueMode.PLAY, null, null)
        assertEquals("sound is nothing to tell", 3, toldOnlySound.size)
    }

    @Test
    fun `of two plays in a row the newer one counts, asked about or not`() {
        playsOnTheFarTv()
        repository.take(listOf(film("first")), QueueMode.PLAY, null, null)
        val first = repository.soundOnly.ask.value!!
        repository.take(listOf(film("second")), QueueMode.PLAY, null, null)
        val second = repository.soundOnly.ask.value!!
        assertEquals("second", second.start.item.id.value)

        repository.soundOnly.answer(first, soundIsEnough = true)
        repository.take(listOf(item("a-podcast")), QueueMode.PLAY, null, null)
        repository.soundOnly.answer(second, soundIsEnough = true)

        assertNull(repository.soundOnly.ask.value)
        assertEquals(listOf("a-podcast"), api.queued.map { it.second.items.single().itemId })
    }

    @Test
    fun `where the person chose to listen, a film is sent without asking`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(far.copy(sound = SoundSettings(audioOnly = true)))))
        repository.refresh("test")
        repository.select("far")

        repository.take(listOf(film("a-film")), QueueMode.PLAY, null, null)

        assertNull(repository.soundOnly.ask.value)
        assertEquals(1, api.queued.size)
    }

    @Test
    fun `on mobile data a TV with its own line home is still offered, until the home server is silent`() = runTest {
        unmetered = false
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, far)))
        repository.refresh("test")
        assertEquals(listOf("phone", "far"), repository.options.value.map { it.id })
        assertTrue(repository.homeAnswers.value)

        api.answer = HomeAnswer.No("off", unreachable = true)
        repeat(5) { repository.refresh("test") }

        assertFalse(repository.homeAnswers.value)
        assertEquals(listOf("phone"), repository.options.value.map { it.id })
    }

    @Test
    fun `carrying on sends the place the phone would have resumed at, not zero`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        resumePoints["a"] = 134_221

        repository.take(listOf(item("a")), QueueMode.PLAY, null, null)

        assertEquals(134_221L, api.queued.single().second.startAtMs)
    }

    @Test
    fun `the place sent is the one of the item that starts, not of the first in the list`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        resumePoints["a"] = 10_000
        resumePoints["b"] = 20_000

        repository.take(listOf(item("a"), item("b")), QueueMode.PLAY, null, MediaItemId("b"))

        assertEquals(20_000L, api.queued.single().second.startAtMs)
    }

    @Test
    fun `an item the phone has no place for names none, so the Pi resumes it as usual`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        repository.take(listOf(item("a")), QueueMode.PLAY, null, null)

        assertNull(api.queued.single().second.startAtMs)
    }

    @Test
    fun `the phone's resolve of the starting item goes with a play on an unmetered network`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        repository.take(listOf(item("a"), item("b")), QueueMode.PLAY, null, MediaItemId("b"))

        assertEquals(listOf(HandedResolve("b", "stored-lookup")), api.queued.single().second.handed)
    }

    @Test
    fun `no resolve is handed over on a metered connection, whose address may not suit the Pi`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        unmetered = false

        repository.take(listOf(item("a")), QueueMode.PLAY, null, null)

        assertTrue(api.queued.single().second.handed.isEmpty())
    }

    @Test
    fun `no resolve is handed over when nothing starts`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        repository.take(listOf(item("a")), QueueMode.END, null, null)

        assertTrue(api.queued.single().second.handed.isEmpty())
    }

    @Test
    fun `adding to the end names no place, because nothing starts`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        resumePoints["a"] = 134_221

        repository.take(listOf(item("a")), QueueMode.END, null, null)

        assertNull(api.queued.single().second.startAtMs)
    }

    private val phoneVideo = PhoneMediaEntry(
        kind = PhoneMediaKind.VIDEO,
        key = PhoneMediaIds.keyOf("42", "/storage/emulated/0/Movies/a.mp4"),
        title = "a",
        path = "/storage/emulated/0/Movies/a.mp4",
        uri = "content://media/external/video/media/42",
    ).toPlayableOrNull()!!

    private suspend fun selectTv(karaoke: Boolean = false) {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv), karaoke = karaoke))
        repository.refresh("test")
        repository.select("lg-tv")
    }

    @Test
    fun `at home a file on this phone is sent to the selected target at its keyed address`() = runTest {
        selectTv()

        val taken = repository.take(listOf(item("a"), phoneVideo), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertTrue(taken)
        val sent = api.queued.single().second.items
        assertEquals(listOf("a", phoneVideo.item.id.value), sent.map { it.itemId })
        assertEquals("http://192.168.1.20:8890/p/0123456789abcdef/media.mp4", sent.last().mediaUrl)
        assertEquals(listOf("/storage/emulated/0/Movies/a.mp4"), phoneFiles.shared)
        assertTrue(playedHere.isEmpty())
    }

    @Test
    fun `away from home a file on this phone is refused with the one home Wi-Fi line and plays here`() = runTest {
        selectTv()
        phoneFiles.onHome = false

        val taken = repository.take(listOf(phoneVideo), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertTrue(taken)
        assertTrue(api.queued.isEmpty())
        assertTrue(phoneFiles.shared.isEmpty())
        assertEquals(listOf(Replayed(listOf(phoneVideo.item.id.value), QueueMode.PLAY)), playedHere)
        val end = ended.single().end as OperationEnd.Failed
        assertTrue(end.why, end.why.contains("📱 Only while this phone is on your home Wi-Fi"))
    }

    @Test
    fun `a file on this phone is sent when the home address has not been learned yet, and says so`() = runTest {
        selectTv()
        phoneFiles.onHome = null

        repository.take(listOf(phoneVideo), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertEquals(1, api.queued.size)
        assertEquals(1, phoneFiles.shared.size)
    }

    @Test
    fun `a file this phone could not share is not sent and plays here with the reason`() = runTest {
        selectTv()
        phoneFiles.address = null

        repository.take(listOf(phoneVideo), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertTrue(api.queued.isEmpty())
        assertEquals(1, playedHere.size)
        val end = ended.single().end as OperationEnd.Failed
        assertTrue(end.why, end.why.contains("could not be shared"))
    }

    @Test
    fun `a karaoke song is not sent to an older home server, and plays here with the reason`() = runTest {
        selectTv()

        repository.take(listOf(tinBoat), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertTrue(api.queued.isEmpty())
        assertEquals(1, playedHere.size)
        val end = ended.single().end as OperationEnd.Failed
        assertTrue(end.why, PhoneFiles.noKaraokeYet in end.why)
    }

    @Test
    fun `without the karaoke page a song stays here, and the reason says that the page is missing`() = runTest {
        hasThePage = false
        selectTv(karaoke = true)

        repository.take(listOf(tinBoat), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertTrue(api.queued.isEmpty())
        val end = ended.single().end as OperationEnd.Failed
        assertTrue(end.why, PhoneFiles.noKaraokePage in end.why)
    }

    @Test
    fun `a home server that can play karaoke is told the page and the id, and this phone shows the name`() = runTest {
        selectTv(karaoke = true)

        repository.take(listOf(tinBoat), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        val sent = api.queued.single().second
        assertEquals(karaokePage, sent.karaoke)
        assertEquals(listOf("karaoke:tin-boat" to KaraokeIds.UNNAMED), sent.items.map { it.itemId to it.title })
        assertTrue(playedHere.isEmpty())
        val shown = repository.targets.value.single { it.target.id == "lg-tv" }.entries.single().item
        assertEquals("Episode karaoke:tin-boat", shown.title)
    }

    @Test
    fun `the page is told again with what is asked of a device that holds a song, and of no other`() = runTest {
        selectTv(karaoke = true)
        repository.command("lg-tv", TargetAction.PAUSE)
        repository.take(listOf(tinBoat), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        repository.command("lg-tv", TargetAction.PLAY)
        scope.advanceUntilIdle()

        assertEquals(listOf(null, karaokePage), api.controlled.map { it.second.karaoke })
    }

    @Test
    fun `a song that the home server refuses plays here with its sentence`() = runTest {
        selectTv(karaoke = true)
        api.queueAnswer = HomeAnswer.No("🏠 the karaoke page is on the home network", httpCode = 422)

        repository.take(listOf(tinBoat), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertEquals(listOf(Replayed(listOf("karaoke:tin-boat"), QueueMode.PLAY)), playedHere)
        val end = ended.single().end as OperationEnd.Failed
        assertTrue(end.why, "the karaoke page is on the home network" in end.why)
    }

    @Test
    fun `playing only on a device refuses a phone file away from home without falling back to the phone`() = runTest {
        selectTv()
        phoneFiles.onHome = false

        val answer = repository.playOnly("lg-tv", listOf(phoneVideo), null, "a test")

        assertEquals(HomeAnswer.No(PhoneFiles.homeWifiOnly, 412), answer)
        assertTrue(api.queued.isEmpty())
        assertTrue(playedHere.isEmpty())
    }

    @Test
    fun `a timer asked for with a play goes in the same request`() = runTest {
        selectTv()
        val ask = TargetSleepAsk(SleepKind.AFTER_TIME, seconds = 900, treat = true)

        repository.playOnly("lg-tv", listOf(item("a")), null, "a test", sleep = ask)

        assertEquals(ask, api.queued.single().second.sleep)
    }

    @Test
    fun `a stop that is lost leaves the target's timer alone, so something still ends it`() = runTest {
        selectTv()
        api.controlAnswer = HomeAnswer.No("no answer", unreachable = true)

        repository.endPlayback("lg-tv")

        assertEquals(listOf(TargetAction.STOP), api.controlled.map { it.second.action })
    }

    @Test
    fun `items that are not files on this phone never ask the phone to share anything`() = runTest {
        selectTv()
        phoneFiles.onHome = false

        repository.take(listOf(item("a")), QueueMode.PLAY, null, null)
        scope.advanceUntilIdle()

        assertEquals(1, api.queued.size)
        assertTrue(phoneFiles.shared.isEmpty())
    }

    @Test
    fun `a Jellyfin-only target gets Jellyfin items, and anything else plays on this phone`() = runTest {
        val jellyfinTv = TargetState(
            Target("jellyfin-tv", "Jellyfin TV", TargetKind.TV),
            plays = TargetPlays.JELLYFIN_ONLY,
        )
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(jellyfinTv)))
        repository.refresh("test")
        repository.select("jellyfin-tv")
        val film = item("jellyfin:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")

        assertTrue(repository.take(listOf(film), QueueMode.PLAY, null, null))
        assertEquals(listOf("jellyfin-tv"), api.queued.map { it.first })

        api.queued.clear()
        repository.refresh("the Pi's own list again")
        assertFalse(repository.take(listOf(item("dQw4w9WgXcQ")), QueueMode.PLAY, null, null))
        val mix = listOf(film, item("dQw4w9WgXcQ"))
        assertFalse("a mix plays here as a whole", repository.take(mix, QueueMode.PLAY, null, null))
        assertTrue(api.queued.isEmpty())
    }

    @Test
    fun `an edit the Pi refuses because the queue changed reads the queue again`() = runTest {
        api.controlAnswer = HomeAnswer.No("⚠️ The queue changed since you looked; showing it again", 409)
        val before = api.reads

        repository.act("tv", TargetControl(com.dewijones92.totum.data.targets.TargetAction.REMOVE, 2, itemId = "x"))
        scope.advanceUntilIdle()

        assertEquals(before + 1, api.reads)
    }

    @Test
    fun `the first colours taken from names are proved in the next report with the names that gave them`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))

        repository.refresh("test")

        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, proved.startsWith("DEVICE_COLOUR_FROM_NAME at "))
        assertTrue(proved, "lg-tv=" in proved && "from the name \"LG TV\"" in proved)
        assertTrue(proved, "bar=" in proved && "from the name \"Soundbar\"" in proved)
    }

    @Test
    fun `a colour that was chosen by hand does not prove the name colouring`() = runTest {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())
        repository.recolour("lg-tv", TargetColours.palette.first { it != TargetColours.forName("LG TV") })
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))

        repository.refresh("test")

        assertEquals("none yet", FirstUses.report().getValue("firstUses"))
    }

    @Before
    fun noFirstUsesLeftOver() = FirstUses.resetForTest()

    @After
    fun tidyFirstUses() = FirstUses.resetForTest()

    @Test
    fun `a chosen colour is shown at once and saved, and only that choice is saved`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("test")
        val chosen = TargetColours.palette.first { it != TargetColours.forName("LG TV") }

        repository.recolour("lg-tv", chosen)

        assertEquals(chosen, repository.colours.value.getValue("lg-tv"))
        assertEquals(mapOf("lg-tv" to chosen), colours.load())
        assertEquals(TargetColours.forName("Soundbar"), repository.colours.value.getValue("bar"))
    }

    @Test
    fun `a chosen colour is cleared back to the one the name gives`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.recolour("lg-tv", TargetColours.palette.first { it != TargetColours.forName("LG TV") })

        repository.resetColour("lg-tv")

        assertEquals(TargetColours.forName("LG TV"), repository.colours.value.getValue("lg-tv"))
        assertEquals(emptyMap<String, Long>(), colours.load())
        assertEquals(emptyMap<String, Long>(), repository.colourChoices.value)
    }

    @Test
    fun `a choice for a device the Pi does not list this minute is kept for when it comes back`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("test")
        val chosen = TargetColours.palette.first { it != TargetColours.forName("Soundbar") }
        repository.recolour("bar", chosen)

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        assertEquals(mapOf("bar" to chosen), colours.load())

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("test")
        assertEquals(chosen, repository.colours.value.getValue("bar"))
    }

    @Test
    fun `colours restored from a backup are added, and never replace what this phone chose`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("test")
        val mine = TargetColours.palette[0]
        val theirs = TargetColours.palette[1]
        repository.recolour("lg-tv", mine)

        repository.restoreColourChoices(mapOf("lg-tv" to theirs, "bar" to theirs))

        assertEquals(mine, repository.colours.value.getValue("lg-tv"))
        assertEquals(theirs, repository.colours.value.getValue("bar"))
        assertEquals(mapOf("lg-tv" to mine, "bar" to theirs), colours.load())
    }

    @Test
    fun `a device renamed on the Pi changes colour with its name, unless a colour was chosen for it`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        val before = repository.colours.value.getValue("lg-tv")

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(TargetState(Target("lg-tv", "Living Room", TargetKind.TV)))))
        repository.refresh("test")

        assertEquals(TargetColours.forName("Living Room"), repository.colours.value.getValue("lg-tv"))
        assertNotEquals(before, repository.colours.value.getValue("lg-tv"))
    }

    @Test
    fun `an answer to a queue request replaces that target's state in the list`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("test")

        repository.queue("lg-tv", TargetQueueRequest(listOf(item("a").toBackup()), QueueMode.REPLACE))

        assertTrue(repository.targets.value.first { it.target.id == "lg-tv" }.playing)
        assertFalse(repository.targets.value.first { it.target.id == "bar" }.playing)
    }

    @Test
    fun `a device first met in an answer to a queue request is painted at once, not left in the phone's colour`() =
        runTest {
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
            repository.refresh("test")
            assertNull(repository.colours.value["bar"])

            repository.queue("bar", TargetQueueRequest(listOf(item("a").toBackup()), QueueMode.REPLACE))

            val painted = repository.colours.value
            assertTrue("bar has a colour", "bar" in painted)
            assertNotEquals(TargetColours.PHONE, painted.getValue("bar"))
            assertNotEquals(painted.getValue("lg-tv"), painted.getValue("bar"))
            assertEquals(TargetColours.forName("bar"), painted.getValue("bar"))
            assertEquals(emptyMap<String, Long>(), colours.load())
        }

    @Test
    fun `the device last used stays the destination from any screen, leaving the queue changes nothing`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        assertEquals("lg-tv", repository.selected.value)
        assertTrue(repository.take(listOf(item("a")), QueueMode.PLAY, null, null))
        assertEquals(1, api.queued.size)
    }

    @Test
    fun `the last used device is remembered across a restart`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        val restarted = TargetsRepository(
            api,
            { Requester("me", "My phone") },
            colours,
            scope,
            operations,
            words = FakeWords,
            playOn = playOn,
            unmetered = { unmetered },
        )
        restarted.refresh("start")

        assertEquals("lg-tv", restarted.selected.value)
    }

    @Test
    fun `a last used device restored from a backup is the one remembered and offered`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")

        repository.restoreLastUsed("lg-tv")

        assertEquals("lg-tv", repository.lastUsed)
        assertEquals("lg-tv", repository.selected.value)
        assertEquals("lg-tv", playOn.load())
    }

    @Test
    fun `away from home a play stays on this phone and the last used device is not offered`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        unmetered = false
        repository.refresh("on mobile data")

        assertEquals(listOf("phone"), repository.options.value.map { it.id })
        assertNull(repository.selected.value)
        assertFalse(repository.take(listOf(item("a")), QueueMode.PLAY, null, null))
        assertTrue(api.queued.isEmpty())
        assertEquals("lg-tv", playOn.load())
    }

    @Test
    fun `away from home a listed browser is not offered either, and picking it earlier does not send a play to it`() =
        runTest {
            val silk = TargetState(Target("browser-fire1", "Silk", TargetKind.BROWSER))
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, silk)))
            repository.refresh("test")
            repository.select("browser-fire1")
            unmetered = false
            repository.refresh("on mobile data")

            assertEquals(listOf("phone"), repository.options.value.map { it.id })
            assertNull(repository.selected.value)
            assertFalse(repository.take(listOf(item("a")), QueueMode.PLAY, null, null))
            assertTrue(api.queued.isEmpty())
        }

    @Test
    fun `every queue request tells the Pi this phone can read starting`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        repository.take(listOf(item("a")), QueueMode.PLAY, null, null)
        repository.playNextOn("lg-tv", TargetEntry(item("b").toBackup()))

        assertEquals(listOf(true, true), api.queued.map { it.second.understandsStarting })
    }

    @Test
    fun `back at home the last used device is the default again`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        unmetered = false
        repository.refresh("on mobile data")
        unmetered = true
        repository.refresh("home Wi-Fi")

        assertEquals("lg-tv", repository.selected.value)
    }

    @Test
    fun `a device the Pi no longer lists is not a destination`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("test")
        repository.select("lg-tv")
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(bar)))
        repository.refresh("again")

        assertNull(repository.selected.value)
        assertFalse(repository.take(listOf(item("a")), QueueMode.PLAY, null, null))
    }

    @Test
    fun `devices that are switched off are listed and offered at home`() = runTest {
        val asleep = tv.copy(power = TargetPower.ASLEEP)
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(asleep, bar)))
        repository.refresh("test")

        assertEquals(listOf("phone", "lg-tv", "bar"), repository.options.value.map { it.id })
        assertEquals(TargetPower.ASLEEP, repository.options.value.first { it.id == "lg-tv" }.power)
    }

    @Test
    fun `one failed read does not take the home devices away, two do`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        api.answer = HomeAnswer.No("down")

        repository.refresh("first failure")
        assertEquals(listOf("phone", "lg-tv"), repository.options.value.map { it.id })

        repository.refresh("second failure")
        assertEquals(listOf("phone"), repository.options.value.map { it.id })
    }

    @Test
    fun `when the Pi stops answering after devices were listed the picker says home devices are unreachable`() =
        runTest {
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
            repository.refresh("test")
            assertFalse(repository.homeUnreachable.value)
            api.answer = HomeAnswer.No("down")

            repository.refresh("first failure")
            assertFalse("one failed read is not yet an outage", repository.homeUnreachable.value)
            repository.refresh("second failure")

            assertTrue(repository.homeUnreachable.value)
            assertEquals(listOf("phone"), repository.options.value.map { it.id })
        }

    @Test
    fun `the unreachable line goes as soon as the Pi answers again`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        api.answer = HomeAnswer.No("down")
        repository.refresh("one")
        repository.refresh("two")
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))

        repository.refresh("back")

        assertFalse(repository.homeUnreachable.value)
        assertEquals(listOf("phone", "lg-tv"), repository.options.value.map { it.id })
    }

    @Test
    fun `a phone that never had a device and was never told to use one says nothing when the Pi is down`() = runTest {
        api.answer = HomeAnswer.No("down")

        repository.refresh("one")
        repository.refresh("two")

        assertFalse(repository.homeUnreachable.value)
    }

    @Test
    fun `a remembered device with the Pi down at launch is reported as unreachable`() = runTest {
        playOn.save("lg-tv")
        val fresh = TargetsRepository(
            api,
            { Requester("me", "My phone") },
            InMemoryTargetColours(),
            scope,
            playOn = playOn,
        )
        api.answer = HomeAnswer.No("down")

        fresh.refresh("one")
        fresh.refresh("two")

        assertTrue(fresh.homeUnreachable.value)
    }

    @Test
    fun `on mobile data with the Pi answering is not reported as unreachable, that is just away`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        unmetered = false

        repository.refresh("on mobile data")

        assertFalse(repository.homeUnreachable.value)
    }

    @Test
    fun `picking wakes a switched-off device only, and the phone clears the choice`() =
        runTest {
            val asleep = tv.copy(power = TargetPower.ASLEEP)
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(asleep, bar)))
            repository.refresh("test")

            repository.choose(repository.options.value.first { it.id == "bar" })
            assertTrue(api.controlled.isEmpty())
            assertEquals("bar", playOn.load())

            repository.choose(repository.options.value.first { it.id == "lg-tv" })
            assertEquals(listOf("lg-tv" to TargetAction.WAKE), api.controlled.map { it.first to it.second.action })
            assertEquals("lg-tv", playOn.load())

            repository.choose(repository.options.value.first { it.isPhone })
            assertNull(repository.selected.value)
            assertNull(playOn.load())
        }

    @Test
    fun `the address to type into a browser is offered at home, and not away, and gone when the Pi stops giving it`() =
        runTest {
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv), browserAddress = "192.168.0.5:8771"))
            repository.refresh("test")
            assertEquals("192.168.0.5:8771", repository.browserAddress.value)

            unmetered = false
            repository.refresh("on mobile data")
            assertNull(repository.browserAddress.value)

            unmetered = true
            repository.refresh("back on Wi-Fi")
            assertEquals("192.168.0.5:8771", repository.browserAddress.value)

            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
            repository.refresh("an older Pi")
            assertNull(repository.browserAddress.value)
        }

    @Test
    fun `a browser the Pi lists is a device like any other, with a colour of its own`() = runTest {
        val silk = TargetState(Target("browser-fire1", "Silk", TargetKind.BROWSER))
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, silk)))
        repository.refresh("test")

        val offered = repository.options.value.first { it.id == "browser-fire1" }
        repository.choose(offered)

        assertEquals("browser-fire1", repository.selected.value)
        assertNotEquals(TargetColours.PHONE, repository.colours.value.getValue("browser-fire1"))
        assertNotEquals(repository.colours.value.getValue("lg-tv"), repository.colours.value.getValue("browser-fire1"))
        assertTrue("a browser is not woken", api.controlled.isEmpty())
    }

    @Test
    fun `a device switched on by hand is offered as such, and picking it while off wakes nothing`() = runTest {
        val mic = TargetState(
            Target("mic", "Soundmic"),
            power = TargetPower.ASLEEP,
            switchedOnByHand = true,
        )
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv.copy(power = TargetPower.ASLEEP), mic)))
        repository.refresh("test")

        val offered = repository.options.value.first { it.id == "mic" }
        repository.choose(offered)

        assertTrue(offered.switchedOnByHand)
        assertFalse(repository.options.value.first { it.id == "lg-tv" }.switchedOnByHand)
        assertTrue("no wake is sent for a speaker that comes on by hand", api.controlled.isEmpty())
        assertEquals("mic", repository.selected.value)
        assertEquals("mic", playOn.load())
    }

    @Test
    fun `an item playing on a device is marked with that device`() = runTest {
        val playing = bar.copy(entries = listOf(TargetEntry(item("a").toBackup())), at = 0, playing = true)
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, playing)))
        repository.refresh("test")

        assertEquals(mapOf("a" to bar.target), repository.playingOn.value)
    }

    @Test
    fun `what is reported is what the Pi really queued, not what was asked for`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        api.queueAnswer = HomeAnswer.Ok(
            TargetState(tv.target, entries = listOf(TargetEntry(item("a").toBackup())), at = 0, playing = true),
        )

        val end = repository.redirect(
            Redirected("lg-tv", "LG TV", listOf(item("a"), item("b")), QueueMode.PLAY, null, null)
        )

        assertEquals(OperationEnd.Done(1), end)
        assertTrue(playedHere.isEmpty())
    }

    @Test
    fun `a Pi that could not start it leaves the items to this phone, with a notice that says so`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        api.queueAnswer = HomeAnswer.Ok(
            TargetState(
                tv.target,
                entries = listOf(TargetEntry(item("a").toBackup())),
                at = 0,
                problem = "⚠️ Couldn't reach LG TV",
            ),
        )

        repository.take(listOf(item("a"), item("b")), QueueMode.PLAY, null, MediaItemId("a"))

        assertEquals(listOf(Replayed(listOf("a", "b"), QueueMode.PLAY)), playedHere)
        val end = ended.single().end as OperationEnd.Failed
        assertTrue(end.why, end.why.startsWith("⚠️") && end.why.contains("LG TV") && end.why.contains("this phone"))
    }

    @Test
    fun `a Pi that refuses the items leaves them to this phone as well`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")
        api.queueAnswer = HomeAnswer.No("❌ Nothing in that was playable on LG TV")

        repository.take(listOf(item("a")), QueueMode.END, null, null)

        assertEquals(listOf(Replayed(listOf("a"), QueueMode.END)), playedHere)
        assertTrue((ended.single().end as OperationEnd.Failed).why.contains("Nothing in that was playable"))
    }

    @Test
    fun `a Pi that took it keeps it, and nothing is played here`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        repository.select("lg-tv")

        repository.take(listOf(item("a"), item("b")), QueueMode.PLAY, null, null)

        assertTrue(playedHere.isEmpty())
        assertEquals(OperationEnd.Done(2), ended.single().end)
    }

    @Test
    fun `a target the Pi says is waking shows on the progress strip until it is awake`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv.copy(power = TargetPower.WAKING))))

        repository.refresh("test")

        assertEquals(
            listOf(OperationKind.WAKE_TARGET to "LG TV"),
            operations.running.value.map { it.kind to it.subject },
        )

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("test")
        scope.advanceUntilIdle()

        assertTrue(operations.running.value.isEmpty())
        val end = ended.single { it.kind == OperationKind.WAKE_TARGET }
        assertEquals(OperationEnd.Done(1), end.end)
    }

    @Test
    fun `a target that keeps waking over several reads is on the strip once`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv.copy(power = TargetPower.WAKING))))

        repository.refresh("one")
        repository.refresh("two")
        repository.refresh("three")

        assertEquals(1, operations.running.value.count { it.kind == OperationKind.WAKE_TARGET })
    }

    @Test
    fun `a TV that did not wake ends the strip with the reason the Pi gave`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv.copy(power = TargetPower.WAKING))))
        repository.refresh("test")

        val failed = tv.copy(
            power = TargetPower.ASLEEP,
            problem = "❌ LG TV didn't wake: check 'Turn on via Wi-Fi' in its settings",
        )
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(failed)))
        repository.refresh("test")
        scope.advanceUntilIdle()

        val end = ended.single { it.kind == OperationKind.WAKE_TARGET }.end
        assertEquals(OperationEnd.Failed("LG TV didn't wake: check 'Turn on via Wi-Fi' in its settings"), end)
    }

    @Test
    fun `a target whose pick starts an app shows as starting, with the Pi's words on failure`() = runTest {
        val kodi = tv.copy(startsApp = true)
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(kodi.copy(power = TargetPower.WAKING))))

        repository.refresh("test")

        assertEquals(
            listOf(OperationKind.START_TARGET_APP to "LG TV"),
            operations.running.value.map { it.kind to it.subject },
        )

        api.answer = HomeAnswer.Ok(
            TargetsAnswer(listOf(kodi.copy(power = TargetPower.ASLEEP, problem = "❌ Kodi didn't start"))),
        )
        repository.refresh("test")
        scope.advanceUntilIdle()

        val end = ended.single { it.kind == OperationKind.START_TARGET_APP }.end
        assertEquals(OperationEnd.Failed("Kodi didn't start"), end)
    }

    @Test
    fun `a wake the phone stops hearing about does not sit on the strip for ever`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv.copy(power = TargetPower.WAKING))))
        repository.refresh("test")

        scope.advanceUntilIdle()

        assertTrue(operations.running.value.isEmpty())
        assertTrue(ended.single { it.kind == OperationKind.WAKE_TARGET }.end is OperationEnd.Failed)
    }

    private fun accepted(vararg ids: String) = TargetState(
        tv.target,
        entries = ids.map { TargetEntry(item(it).toBackup()) },
        at = 0,
        starting = true,
    )

    private fun started(playing: Boolean, trouble: TargetTrouble? = null, vararg ids: String) = HomeAnswer.Ok(
        TargetsAnswer(
            listOf(
                tv.copy(
                    entries = ids.map { TargetEntry(item(it).toBackup()) },
                    at = 0,
                    playing = playing,
                    trouble = trouble,
                    problem = trouble?.kind?.name,
                ),
            ),
        ),
    )

    private fun playOn(vararg ids: String) =
        Redirected("lg-tv", "LG TV", ids.map { item(it) }, QueueMode.PLAY, null, null)

    @Test
    fun `a Pi that says it is starting is watched, and when it plays nothing is played here`() = runTest {
        api.queueAnswer = HomeAnswer.Ok(accepted("a", "b"))
        api.readAnswers += HomeAnswer.Ok(TargetsAnswer(listOf(accepted("a", "b"))))
        api.readAnswers += started(true, null, "a", "b")

        val end = repository.redirect(playOn("a", "b"))

        assertEquals(OperationEnd.Done(2), end)
        assertTrue(playedHere.isEmpty())
        assertTrue("nothing was taken off the Pi", api.controlled.isEmpty())
        assertEquals(2, api.reads)
    }

    @Test
    fun `a Pi that finishes starting without playing gets the items played here, and taken off it`() = runTest {
        api.queueAnswer = HomeAnswer.Ok(accepted("a", "b"))
        api.readAnswers += started(false, TargetTrouble(TroubleKind.NOT_CONNECTED), "a", "b")

        val end = repository.redirect(playOn("a", "b"))

        assertEquals(listOf(Replayed(listOf("a", "b"), QueueMode.PLAY)), playedHere)
        val why = (end as OperationEnd.Failed).why
        assertTrue(why, why.contains("NOT_CONNECTED on LG TV"))
        val (id, control) = api.controlled.single()
        assertEquals("lg-tv", id)
        assertEquals(TargetAction.REMOVE, control.action)
        assertEquals(listOf("a", "b"), control.itemIds)
        assertTrue("a withdrawn item that has started must stop, not move on", control.stopIfCurrent)
    }

    @Test
    fun `a Pi whose start the phone loses track of is not left starting for ever`() = runTest {
        api.queueAnswer = HomeAnswer.Ok(accepted("a"))
        api.answer = HomeAnswer.No("❌ The home server didn't answer")

        val end = repository.redirect(playOn("a"))

        assertEquals(listOf(Replayed(listOf("a"), QueueMode.PLAY)), playedHere)
        assertTrue(end is OperationEnd.Failed)
        assertEquals(TargetAction.REMOVE, api.controlled.single().second.action)
    }

    @Test
    fun `an answer that never came is checked against the Pi before the phone plays it as well`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = started(true, null, "a")

        val end = repository.redirect(playOn("a"))

        assertEquals(OperationEnd.Done(1), end)
        assertTrue("the Pi had it, so the phone did not", playedHere.isEmpty())
        assertTrue(api.controlled.isEmpty())
    }

    @Test
    fun `an answer that never came, with the items not on the Pi, is played here and nothing is taken off`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))

        repository.redirect(playOn("a"))

        assertEquals(listOf(Replayed(listOf("a"), QueueMode.PLAY)), playedHere)
        assertTrue(api.controlled.isEmpty())
    }

    @Test
    fun `an answer that never came and a Pi that cannot be read is played here and taken off`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = HomeAnswer.No("❌ The home server didn't answer")

        repository.redirect(playOn("a"))

        assertEquals(listOf(Replayed(listOf("a"), QueueMode.PLAY)), playedHere)
        assertEquals(TargetAction.REMOVE, api.controlled.single().second.action)
    }

    @Test
    fun `taking off what was sent never takes what the target already held`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = HomeAnswer.No("❌ The home server didn't answer")

        repository.redirect(
            Redirected(
                "lg-tv",
                "LG TV",
                listOf(item("x"), item("a")),
                QueueMode.END,
                null,
                null,
                heldBefore = setOf("x")
            ),
        )

        assertEquals(listOf("a"), api.controlled.single().second.itemIds)
    }

    @Test
    fun `an add whose answer was lost but which the Pi holds is accepted, not undone`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = HomeAnswer.Ok(
            TargetsAnswer(listOf(tv.copy(entries = listOf("x", "a").map { TargetEntry(item(it).toBackup()) }, at = 0))),
        )

        val end = repository.redirect(
            Redirected(
                "lg-tv",
                "LG TV",
                listOf(item("x"), item("a")),
                QueueMode.END,
                null,
                null,
                heldBefore = setOf("x")
            ),
        )

        assertEquals(OperationEnd.Done(2), end)
        assertTrue("the Pi had accepted the add, so it is not played here", playedHere.isEmpty())
        assertTrue("and nothing is taken off it", api.controlled.isEmpty())
    }

    @Test
    fun `a play whose answer was lost, of an item the Pi already held, is accepted when the Pi is playing it`() =
        runTest {
            api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
            api.answer = started(true, null, "a")

            val end = repository.redirect(
                Redirected("lg-tv", "LG TV", listOf(item("a")), QueueMode.PLAY, null, null, heldBefore = setOf("a")),
            )

            assertEquals(OperationEnd.Done(1), end)
            assertTrue("the Pi is playing it, so the phone must not also play it", playedHere.isEmpty())
            assertTrue("and nothing is taken off it", api.controlled.isEmpty())
        }

    @Test
    fun `a replace whose answer was lost is accepted when the Pi's current item is one it was asked for`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = started(true, null, "a", "b")

        val end = repository.redirect(
            Redirected(
                "lg-tv",
                "LG TV",
                listOf(item("a"), item("b")),
                QueueMode.REPLACE,
                null,
                null,
                heldBefore = setOf("a", "b"),
            ),
        )

        assertEquals(OperationEnd.Done(2), end)
        assertTrue(playedHere.isEmpty())
    }

    @Test
    fun `a play whose answer was lost is not accepted because the Pi plays some other item`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")
        api.answer = started(true, null, "z", "a")

        repository.redirect(playOn("a"))

        assertEquals(listOf(Replayed(listOf("a"), QueueMode.PLAY)), playedHere)
        assertEquals(listOf("a"), api.controlled.single().second.itemIds)
    }

    @Test
    fun `the answered line names what each number counts, not a bare queued`() = runTest {
        val logged = mutableListOf<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            api.queueAnswer = HomeAnswer.Ok(started(true, null, "x", "a", "b").value.targets.single())
            val end = repository.redirect(
                Redirected("lg-tv", "LG TV", listOf(item("a")), QueueMode.PLAY, null, null, heldBefore = setOf("x")),
            )

            assertEquals(OperationEnd.Done(1), end)
            val lines = logged.filter { "LG TV answered PLAY of 1" in it }
            assertEquals(lines.toString(), 1, lines.size)
            val line = lines.single()
            assertTrue(line, "askedHeld=1" in line && "entries=3" in line && "stillToCome=" in line)
            assertFalse(line, "queued=" in line)
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }
    }

    @Test
    fun `a clear refusal is played here with nothing to take off`() = runTest {
        api.queueAnswer = HomeAnswer.No("❌ Nothing in that was playable on LG TV", 422)

        repository.redirect(playOn("a"))

        assertEquals(listOf(Replayed(listOf("a"), QueueMode.PLAY)), playedHere)
        assertTrue(api.controlled.isEmpty())
        assertEquals(0, api.reads)
    }

    @Test
    fun `the Pi's problem is composed from its kind, its item and its reason, with the phone's own words`() = runTest {
        val state = tv.copy(
            entries = listOf(TargetEntry(item("a").toBackup())),
            trouble = TargetTrouble(TroubleKind.COULD_NOT_PLAY, "a", "it is not on this Pi"),
            problem = "❌ plain Pi text",
        )

        assertEquals("COULD_NOT_PLAY on LG TV for Episode a: it is not on this Pi", repository.troubleLine(state))
        assertEquals("plain", repository.troubleLine(tv.copy(problem = "plain")))
        assertNull(repository.troubleLine(tv))
    }

    @Test
    fun `the words for a problem are asked for the kind of device, so a browser is closed, not switched off`() =
        runTest {
            val silk = TargetState(
                Target("browser-fire1", "Silk", TargetKind.BROWSER),
                trouble = TargetTrouble(TroubleKind.SWITCHED_OFF),
            )

            FakeWords.kindsAsked.clear()
            repository.troubleLine(silk)

            assertEquals(listOf(TargetKind.BROWSER), FakeWords.kindsAsked)
        }

    @Test
    fun `the words are told what kind of target the trouble is on`() = runTest {
        repository.troubleLine(bar.copy(trouble = TargetTrouble(TroubleKind.SWITCHED_OFF)))
        assertEquals(TargetKind.SPEAKER, FakeWords.kindsAsked.last())

        repository.troubleLine(tv.copy(trouble = TargetTrouble(TroubleKind.SWITCHED_OFF)))
        assertEquals(TargetKind.TV, FakeWords.kindsAsked.last())
    }

    @Test
    fun `a 401 says to sign in again, wherever it came from`() = runTest {
        api.controlAnswer = HomeAnswer.No("❌ The home server said no (HTTP 401)", 401)

        repository.act("lg-tv", TargetControl(TargetAction.NEXT))
        scope.advanceUntilIdle()

        assertEquals("SIGN IN AGAIN", repository.problem.value)

        api.answer = HomeAnswer.No("❌ The home server said no (HTTP 401)", 401)
        repository.refresh("test")
        assertEquals("SIGN IN AGAIN", repository.problem.value)
    }

    @Test
    fun `an action that failed stays on screen through the next successful read`() = runTest {
        api.controlAnswer = HomeAnswer.No("❌ The home server didn't answer")
        repository.act("lg-tv", TargetControl(TargetAction.NEXT))
        scope.advanceUntilIdle()
        assertEquals("❌ The home server didn't answer", repository.problem.value)

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("a read that worked")

        assertEquals("❌ The home server didn't answer", repository.problem.value)

        api.controlAnswer = null
        repository.act("lg-tv", TargetControl(TargetAction.NEXT))
        scope.advanceUntilIdle()
        assertNull(repository.problem.value)
    }

    @Test
    fun `a read that lists the same targets again is logged once and a changed list is logged again`() = runTest {
        val lines = mutableListOf<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ ->
            if (tag == "targets" && message.startsWith("read (")) lines += message
        }
        try {
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
            repository.refresh("first")
            repository.refresh("second")
            api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
            repository.refresh("third")
        } finally {
            Diag.sink = before
        }

        assertEquals(listOf("read (first): LG TV[0], Soundbar[0]", "read (third): LG TV[0]"), lines)
    }

    @Test
    fun `every control the phone sends is logged with what it was`() = runTest {
        val lines = mutableListOf<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "targets") lines += message }
        try {
            repository.act("lg-tv", TargetControl(TargetAction.SEEK, positionMs = 42_000))
            repository.act("lg-tv", TargetControl(TargetAction.REMOVE, index = 3, itemId = "x"))
            scope.advanceUntilIdle()
        } finally {
            Diag.sink = before
        }

        assertTrue(
            lines.toString(),
            lines.any { it.startsWith("sending to lg-tv: SEEK") && it.contains("positionMs=42000") }
        )
        assertTrue(lines.toString(), lines.any { it.startsWith("sending to lg-tv: REMOVE index=3 itemId=x") })
        assertTrue(lines.toString(), lines.any { it.startsWith("lg-tv answered SEEK") })
    }

    @Test
    fun `a target that is asleep is not on the strip, only waking is`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv.copy(power = TargetPower.ASLEEP))))

        repository.refresh("test")

        assertTrue(operations.running.value.isEmpty())
    }

    @Test
    fun `a sleep timer for a target goes to the Pi with the fade from the setting`() = runTest {
        repository.startSleep("lg-tv", 30.minutes)
        fade = 0.seconds
        repository.startSleep("lg-tv", 5.minutes)

        val (id, first) = api.controlled.first()
        assertEquals("lg-tv", id)
        assertEquals(TargetAction.SLEEP, first.action)
        assertEquals(SleepKind.AFTER_TIME, first.sleep!!.kind)
        assertEquals(1_800, first.sleep!!.seconds)
        assertEquals(20, first.sleep!!.fadeSeconds)
        assertEquals(
            "a fade of none is sent as none, not defaulted",
            0,
            api.controlled.last().second.sleep!!.fadeSeconds
        )
    }

    @Test
    fun `a switch-off change goes to the Pi as the sleep timer it was asked for, unchanged`() = runTest {
        val ask = TargetSleepAsk(SleepKind.AFTER_TIME, 600, 20, switchOff = true, onlySwitchOff = true)

        repository.changeSleepSwitchOff("lg-tv", SwitchOffTick.UpdateTimer(ask, "a countdown is armed"))

        assertEquals(listOf("lg-tv" to TargetControl(TargetAction.SLEEP, sleep = ask)), api.controlled)
    }

    @Test
    fun `a switch-off the phone could not change sends nothing and the strip says why`() = runTest {
        repository.switchOffNotChanged("lg-tv", SwitchOffTick.CannotNameItems("cannot name 5 item(s)"))

        assertEquals(emptyList<Pair<String, TargetControl>>(), api.controlled)
        assertEquals("SWITCH OFF NOT CHANGED on lg-tv", repository.problem.value)
    }

    @Test
    fun `stopping after items names them and the title, and cancelling sends the off kind`() = runTest {
        repository.sleepAfterItems("bar", listOf("t1", "t2"), "Guitar Recital")
        repository.cancelSleep("bar")

        val ask = api.controlled.first().second.sleep!!
        assertEquals(SleepKind.AFTER_ITEMS, ask.kind)
        assertEquals(listOf("t1", "t2"), ask.itemIds)
        assertEquals("Guitar Recital", ask.title)
        assertEquals(SleepKind.OFF, api.controlled.last().second.sleep!!.kind)
    }

    @Test
    fun `a sleep timer does not switch the target off unless asked to`() = runTest {
        repository.startSleep("lg-tv", 30.minutes)
        repository.startSleep("lg-tv", 30.minutes, switchOff = true)
        repository.sleepAfterItems("lg-tv", listOf("t1"), null, switchOff = true)

        assertEquals(
            listOf(false, true, true),
            api.controlled.map { it.second.sleep!!.switchOff },
        )
    }

    @Test
    fun `switching a target off is its own command, sent to that target`() = runTest {
        repository.command("lg-tv", TargetAction.SWITCH_OFF)

        val (id, control) = api.controlled.single()
        assertEquals("lg-tv", id)
        assertEquals(TargetAction.SWITCH_OFF, control.action)
    }

    private fun playingOn(target: Target, id: String, playing: Boolean = true) = TargetState(
        target,
        entries = listOf(TargetEntry(item(id).toBackup())),
        at = 0,
        playing = playing,
    )

    @Test
    fun `the first read of the devices only learns what is already playing and records nothing`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(playingOn(tv.target, "a"))))

        repository.refresh("first")

        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `an item that begins playing on a device later is recorded against that device`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("first")

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(playingOn(tv.target, "a"), bar)))
        repository.refresh("second")

        assertEquals(listOf("a" to PlayedOn("lg-tv", "📺 LG TV")), recorded)
    }

    @Test
    fun `reading the same playing item again does not record it twice`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("first")
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(playingOn(tv.target, "a"))))

        repository.refresh("second")
        repository.refresh("third")

        assertEquals(1, recorded.size)
    }

    @Test
    fun `a play sent to a device from the phone is recorded when its answer shows it playing`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv, bar)))
        repository.refresh("first")

        repository.queue("lg-tv", TargetQueueRequest(listOf(item("a").toBackup()), QueueMode.REPLACE))

        assertEquals(listOf("a" to PlayedOn("lg-tv", "📺 lg-tv")), recorded)
    }

    @Test
    fun `a device that is only paused on an item records nothing`() = runTest {
        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(tv)))
        repository.refresh("first")

        api.answer = HomeAnswer.Ok(TargetsAnswer(listOf(playingOn(tv.target, "a", playing = false))))
        repository.refresh("second")

        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `everything sent to a device says which segments this phone skips`() = runTest {
        val choosy = TargetsRepository(
            api,
            { Requester("me", "My phone") },
            colours,
            scope,
            skipCategories = { setOf(SkipCategory.SPONSOR, SkipCategory.INTRO) },
        )

        choosy.queue("tv", TargetQueueRequest(emptyList(), QueueMode.PLAY))

        assertEquals(listOf("intro", "sponsor"), api.queued.single().second.skipCategories)
    }
}
