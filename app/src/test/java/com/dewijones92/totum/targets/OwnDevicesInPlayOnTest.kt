package com.dewijones92.totum.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.data.targets.PlayOnHint
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.targets.wake.WakeGate
import com.dewijones92.totum.targets.wake.Wakes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A device that somebody else holds is one more device in Play on…, and four things about it are different. */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnDevicesInPlayOnTest {
    private fun item(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Episode $id", publishedAt = null, duration = null),
        PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$id.mp3")),
    )

    private val tablet = TargetState(
        Target("tablet", "Example Tablet", TargetKind.OWN_DEVICE),
        entries = listOf("a", "b", "c").map { TargetEntry(item(it).toBackup()) },
        at = 0,
        playing = true,
    )
    private val tv = TargetState(Target("tv", "Example TV", TargetKind.TV))

    private class Home(var states: List<TargetState>) : TargetsApi {
        var answer: HomeAnswer<TargetState>? = null
        val sent = mutableListOf<TargetQueueRequest>()
        val ordered = mutableListOf<TargetControl>()

        override suspend fun targets(): HomeAnswer<TargetsAnswer> =
            HomeAnswer.Ok(TargetsAnswer(states, queueEdits = QueueEdit.VERSION))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            sent += request
            return answer ?: HomeAnswer.Ok(states.first { it.target.id == id })
        }

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            ordered += control
            return answer ?: HomeAnswer.Ok(states.first { it.target.id == id })
        }
    }

    private val home = Home(listOf(tablet, tv))
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val kept = InMemoryPlayOn()
    private val playedHere = mutableListOf<String>()
    private val logged = mutableListOf<String>()
    private var onForMs = 0L
    private var atHome = true
    private val playOnTheTablet =
        Redirected("tablet", "Example Tablet", listOf(item("x")), QueueMode.PLAY, null, null)
    private val targets = TargetsRepository(
        home,
        { Requester("me", "Example Phone") },
        InMemoryTargetColours(),
        scope,
        playHere = { items, _, _, _ -> playedHere += items.map { it.item.id.value } },
        playOn = kept,
        playLog = { item, _, _ -> logged += item.item.id.value },
        karaoke = KaraokeOnDevices(page = { KaraokePageAsk("https://songs.example/sing") }),
        elapsed = { onForMs },
        wakes = Wakes(WakeGate({ atHome })),
    )

    @Test
    fun `it is chosen for a while and never remembered`() = runTest {
        targets.refresh("test")
        targets.select("tablet")
        assertEquals("tablet", targets.selected.value)
        assertNull(kept.load())
        assertNull("a backup would bring it back", targets.lastUsed)

        onForMs = 9 * MINUTE_MS
        assertEquals("Example Tablet", targets.elsewhere())
        targets.lookedAt("tablet")
        onForMs = 18 * MINUTE_MS
        assertEquals("a look counts", "Example Tablet", targets.elsewhere())
        onForMs = 28 * MINUTE_MS
        assertNull(targets.elsewhere())
        assertNull(targets.selected.value)
    }

    @Test
    fun `a TV stays chosen as before`() = runTest {
        targets.refresh("test")
        targets.select("tv")
        onForMs = 600 * MINUTE_MS
        assertEquals("Example TV", targets.elsewhere())
        assertEquals("tv", kept.load())
    }

    @Test
    fun `away from home it is sent what it is sent, and nobody is asked whether to wake it`() = runTest {
        atHome = false
        home.states = listOf(tablet.copy(playing = false, power = TargetPower.ASLEEP, alsoWakes = "Example TV"), tv)
        targets.refresh("test")

        targets.redirect(playOnTheTablet)
        targets.control("tablet", TargetControl(TargetAction.PLAY))

        assertEquals(listOf("x"), home.sent.flatMap { it.items }.map { it.itemId })
        assertEquals(listOf(TargetAction.PLAY), home.ordered.map { it.action })
        assertTrue("no way back is offered either", targets.wakes.wayBack.woken.value.isEmpty())
    }

    @Test
    fun `what was not delivered is said, and not played here`() = runTest {
        targets.refresh("test")
        home.answer = HomeAnswer.No("😴 It is asleep", 410)
        val end = targets.redirect(playOnTheTablet)
        assertEquals(OperationEnd.Failed("⚠️ Example Tablet: It is asleep"), end)
        assertTrue(playedHere.isEmpty())
        assertEquals(1, home.sent.size)
    }

    @Test
    fun `what waits for a game is said to wait`() = runTest {
        targets.refresh("test")
        home.answer = HomeAnswer.Ok(tablet.copy(playing = false, gameOpen = true))
        val end = targets.redirect(playOnTheTablet)
        assertTrue("$end", (end as OperationEnd.Done).note.orEmpty().startsWith("🎮"))
    }

    @Test
    fun `what somebody else plays there is no part of this phone's history`() = runTest {
        targets.refresh("one")
        home.states = listOf(tablet.copy(at = 1), tv)
        targets.refresh("two")
        targets.control("tablet", TargetControl(TargetAction.NEXT))
        assertTrue("$logged", logged.isEmpty())
    }

    @Test
    fun `only a removed row can be put back`() = runTest {
        targets.refresh("test")
        val queue = targets.queues.on("tablet")
        assertFalse(queue.edit(QueueEdit.MoveToEdge(listOf("c"), top = true))!!.canGoBack)
        assertTrue(queue.edit(QueueEdit.Remove(listOf("b")))!!.canGoBack)
    }

    @Test
    fun `a karaoke song goes there with its name and without the page, whatever the home server can play`() = runTest {
        val song = item("karaoke:tin-boat").copy(handle = PlayHandle.Karaoke(KaraokeSongId.parse("tin-boat")!!))
        home.states = listOf(tablet.copy(entries = listOf(TargetEntry(song.toBackup()))), tv)
        targets.refresh("test")
        targets.redirect(Redirected("tablet", "Example Tablet", listOf(song), QueueMode.PLAY, null, null))
        val sent = home.sent.single()
        assertEquals(listOf("Episode karaoke:tin-boat"), sent.items.map { it.title })
        assertNull(sent.karaoke)

        targets.control("tablet", TargetControl(TargetAction.PAUSE))
        assertNull(home.ordered.single().karaoke)
    }

    @Test
    fun `asleep it says where to wake it`() = runTest {
        home.states = listOf(tablet.copy(power = TargetPower.ASLEEP, switchedOnByHand = true))
        targets.refresh("test")
        assertEquals(PlayOnHint.OPEN_TOTUM_THERE, targets.options.value.single { it.id == "tablet" }.hint)
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
