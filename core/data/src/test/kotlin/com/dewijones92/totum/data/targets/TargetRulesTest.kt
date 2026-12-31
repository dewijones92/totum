package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetRulesTest {

    private fun video(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("c"), "Blonk $id", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private fun podcast(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private val owner = Requester("dewi-phone", "Dewi's phone")
    private val wife = Requester("wife-phone", "Wife's phone")

    @Test
    fun `only an item queued from the owner's phone reports to YouTube`() {
        val mine = QueueEntry(video("aaaaaaaaaaa")).toTargetEntry(owner, owner.id)
        val hers = QueueEntry(video("bbbbbbbbbbb")).toTargetEntry(wife, owner.id)
        val anonymous = QueueEntry(video("ccccccccccc")).toTargetEntry()

        assertEquals("aaaaaaaaaaa", TargetReporting.videoIdToReport(mine, signedIn = true))
        assertNull(TargetReporting.videoIdToReport(hers, signedIn = true))
        assertNull(TargetReporting.videoIdToReport(anonymous, signedIn = true))
    }

    @Test
    fun `nothing is reported while the Pi is signed out, and a podcast is never reported`() {
        val mine = QueueEntry(video("aaaaaaaaaaa")).toTargetEntry(owner, owner.id)
        val episode = QueueEntry(podcast("p1")).toTargetEntry(owner, owner.id)

        assertNull(TargetReporting.videoIdToReport(mine, signedIn = false))
        assertNull(TargetReporting.videoIdToReport(episode, signedIn = true))
        assertEquals("the Pi is not signed in to YouTube", TargetReporting.why(mine, signedIn = false))
        assertEquals("not a YouTube video", TargetReporting.why(episode, signedIn = true))
        val hers = QueueEntry(video("bbbbbbbbbbb")).toTargetEntry(wife, owner.id)
        assertTrue(TargetReporting.why(hers, true).contains("Wife"))
    }

    @Test
    fun `who added an item travels with it`() {
        val entry = QueueEntry(video("aaaaaaaaaaa")).toTargetEntry(wife, owner.id)

        assertEquals("Wife's phone", entry.addedBy)
        assertFalse(entry.reportsToYouTube)
    }

    @Test
    fun `sending to a TV moves the playing item and the rest of its group, not what came before`() {
        val blonk = QueueGroup("shuffle:blonk", "Blonk")
        val snapshot = QueueSnapshot(
            listOf(
                QueueEntry(podcast("solo")),
                QueueEntry(video("aaaaaaaaaaa"), blonk),
                QueueEntry(video("bbbbbbbbbbb"), blonk),
                QueueEntry(video("ccccccccccc"), blonk),
                QueueEntry(podcast("after")),
            ),
            currentIndex = 2,
        )

        val plan = SendTo.plan(snapshot, playingPositionMs = 42_000)!!

        assertEquals(listOf("bbbbbbbbbbb", "ccccccccccc"), plan.items.map { it.itemId })
        assertEquals("bbbbbbbbbbb", plan.startItemId)
        assertEquals(42_000L, plan.startAtMs)
        assertEquals(listOf(2, 3), plan.toRemove)
        assertEquals("Blonk", plan.groupTitle)
    }

    @Test
    fun `a send is an insert after what plays there, never a replace of the target's queue`() {
        val blonk = QueueGroup("shuffle:blonk", "Blonk")
        val snapshot = QueueSnapshot(
            listOf(QueueEntry(video("aaaaaaaaaaa"), blonk), QueueEntry(video("bbbbbbbbbbb"), blonk)),
            currentIndex = 0,
        )
        val plan = SendTo.plan(snapshot, playingPositionMs = 9_000)!!

        val request = plan.request(owner)

        assertEquals(QueueMode.PLAY, request.mode)
        assertEquals(plan.items, request.items)
        assertEquals("aaaaaaaaaaa", request.startItemId)
        assertEquals(9_000L, request.startAtMs)
        assertEquals("Blonk", request.groupTitle)
        assertEquals(owner, request.from)
    }

    @Test
    fun `how a device begins each item follows from what it was sent`() {
        val items = listOf(podcast("a"), podcast("b")).map { it.toBackup() }
        val begun = { request: TargetQueueRequest -> listOf("a", "b").map(request::begunOf) }
        val run = TargetQueueRequest(items, QueueMode.PLAY, startAtMs = 60_000)

        assertEquals(listOf(Begun.TOLD, Begun.LATER), begun(run))
        assertEquals(listOf(Begun.LATER, Begun.TOLD), begun(run.copy(startItemId = "b")))
        assertEquals("no place to tell", listOf(Begun.CHOSEN, Begun.LATER), begun(run.copy(startAtMs = null)))
        assertEquals(listOf(Begun.LATER, Begun.LATER), begun(run.copy(shuffle = true)))
        assertEquals(listOf(Begun.LATER, Begun.LATER), begun(run.copy(mode = QueueMode.END, startAtMs = null)))
        val one = TargetQueueRequest(items.take(1), QueueMode.NEXT)
        assertEquals("picked by itself", Begun.CHOSEN, one.begunOf("a"))
    }

    @Test
    fun `an ungrouped item is sent alone, and nothing playing sends nothing`() {
        val snapshot = QueueSnapshot(listOf(QueueEntry(podcast("a")), QueueEntry(podcast("b"))), currentIndex = 0)

        assertEquals(listOf("a"), SendTo.plan(snapshot, 0)!!.items.map { it.itemId })
        assertNull(SendTo.plan(QueueSnapshot(snapshot.entries), 0))
    }

    @Test
    fun `sound settings say whether they change anything`() {
        assertFalse(SoundSettings().changesSound)
        assertTrue(SoundSettings(skipSilence = true).changesSound)
        assertTrue(SoundSettings(boost = VolumeBoost.AUTO).changesSound)
    }

    @Test
    fun `a request and a state survive the wire`() {
        val request = TargetQueueRequest(
            listOf(video("aaaaaaaaaaa").toBackup()),
            QueueMode.REPLACE,
            from = owner,
            startAtMs = 5_000,
            startItemId = "aaaaaaaaaaa",
        )
        val text = TargetsJson.encodeToString(TargetQueueRequest.serializer(), request)
        assertEquals(request, TargetsJson.decodeFromString(TargetQueueRequest.serializer(), text))

        val state = TargetState(Target("tv", "LG", TargetKind.TV), sound = SoundSettings(true, VolumeBoost.AUTO))
        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), state),
        )
        assertEquals(state, back)
    }

    @Test
    fun `a target shows a picture only when its kind has one and what plays is not plain sound`() {
        val tv = Target("tv", "LG TV", TargetKind.TV)
        val speaker = Target("bar", "Soundbar")
        fun state(target: Target, item: PlayableItem?) = TargetState(
            target,
            entries = listOfNotNull(item?.let { QueueEntry(it).toTargetEntry() }),
            at = if (item == null) -1 else 0,
        )

        val getsOnlySound = state(tv.copy(soundOnly = true), video("aaaaaaaaaaa"))
        assertFalse(getsOnlySound.showsPicture)
        assertFalse("there is no picture to choose", getsOnlySound.offersListenOrWatch)
        assertTrue(getsOnlySound.offersSkipSilence)
        assertTrue(state(tv, video("aaaaaaaaaaa")).showsPicture)
        assertTrue(state(tv, video("aaaaaaaaaaa")).offersListenOrWatch)
        assertFalse(state(tv, video("aaaaaaaaaaa")).copy(sound = SoundSettings(audioOnly = true)).showsPicture)
        assertTrue(state(tv, video("aaaaaaaaaaa")).copy(sound = SoundSettings(audioOnly = true)).offersSkipSilence)
        assertTrue(state(tv, video("aaaaaaaaaaa")).copy(sound = SoundSettings(audioOnly = true)).offersListenOrWatch)
        assertFalse(state(tv, podcast("p1")).showsPicture)
        assertFalse(state(tv, podcast("p1")).offersListenOrWatch)
        assertFalse(state(speaker, video("aaaaaaaaaaa")).showsPicture)
        assertFalse(state(speaker, video("aaaaaaaaaaa")).offersListenOrWatch)
        assertFalse(state(tv, null).showsPicture)
        assertFalse(state(tv, null).offersListenOrWatch)
    }

    @Test
    fun `sound audioOnly survives the wire and defaults to false for older states`() {
        val state = TargetState(
            Target("tv", "LG", TargetKind.TV),
            sound = SoundSettings(audioOnly = true),
        )
        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), state),
        )
        assertTrue(back.sound.audioOnly)

        val old = """{"target":{"id":"tv","label":"LG","kind":"TV"},"sound":{"skipSilence":false,"boost":"OFF"}}"""
        assertFalse(TargetsJson.decodeFromString(TargetState.serializer(), old).sound.audioOnly)
    }

    @Test
    fun `a TV showing a picture is offered boost, but not skipping silences, which would cut the picture's sound`() {
        val tv = Target("tv", "LG TV", TargetKind.TV)
        fun state(item: PlayableItem) = TargetState(tv, entries = listOf(QueueEntry(item).toTargetEntry()), at = 0)

        val picture = state(video("aaaaaaaaaaa"))
        val sound = state(podcast("p1"))

        assertTrue(picture.showsPicture)
        assertTrue("boost works on the audio the Pi re-encodes for the TV", picture.offersBoost)
        assertFalse("the picture cannot be cut to match", picture.offersSkipSilence)
        assertTrue(sound.offersBoost)
        assertTrue(sound.offersSkipSilence)
    }

    private fun live(id: String, kind: MediaContentKind = MediaContentKind.LIVE) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("c"),
            "Radio $id",
            publishedAt = null,
            duration = null,
            contentKind = kind,
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private fun playing(item: PlayableItem, durationMs: Long?, live: Boolean = false) = TargetState(
        Target("tv", "LG TV", TargetKind.TV),
        entries = listOf(QueueEntry(item).toTargetEntry()),
        at = 0,
        durationMs = durationMs,
        live = live,
    )

    @Test
    fun `a live item has no length to show, whatever duration a player reported`() {
        val radio = playing(live("aaaaaaaaaaa"), durationMs = 43_199_000)

        assertTrue(radio.isLive)
        assertNull(radio.shownLengthMs)
    }

    @Test
    fun `a target that says it is live shows no length even for an item not marked live`() {
        val radio = playing(live("aaaaaaaaaaa", MediaContentKind.STANDARD), durationMs = 43_199_000, live = true)

        assertTrue(radio.isLive)
        assertNull(radio.shownLengthMs)
    }

    @Test
    fun `an item that is not live shows its length, and none when it is unknown`() {
        val talk = playing(live("aaaaaaaaaaa", MediaContentKind.STANDARD), durationMs = 90_000)

        assertFalse(talk.isLive)
        assertEquals(90_000L, talk.shownLengthMs)
        assertNull(talk.copy(durationMs = null).shownLengthMs)
        assertNull(talk.copy(durationMs = 0).shownLengthMs)
    }

    @Test
    fun `a state with no live field from an older Pi reads as not live`() {
        val old = """{"target":{"id":"tv","label":"LG TV","kind":"TV"}}"""

        assertFalse(TargetsJson.decodeFromString(TargetState.serializer(), old).live)
    }

    @Test
    fun `a state from an older Pi with no power reads as on, and a sleeping one survives the wire`() {
        val old = """{"target":{"id":"tv","label":"LG TV","kind":"TV"}}"""
        assertEquals(TargetPower.ON, TargetsJson.decodeFromString(TargetState.serializer(), old).power)

        val asleep = TargetState(Target("tv", "LG TV", TargetKind.TV), power = TargetPower.ASLEEP)
        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), asleep),
        )
        assertEquals(TargetPower.ASLEEP, back.power)
    }

    @Test
    fun `a sleep control and the sleep a target reports survive the wire, and an older Pi reports none`() {
        val ask = TargetSleepAsk(SleepKind.AFTER_ITEMS, fadeSeconds = 20, itemIds = listOf("a", "b"), title = "Album")
        val text = TargetsJson.encodeToString(
            TargetControl.serializer(),
            TargetControl(TargetAction.SLEEP, sleep = ask),
        )
        val control = TargetsJson.decodeFromString(TargetControl.serializer(), text)
        assertEquals(TargetAction.SLEEP, control.action)
        assertEquals(ask, control.sleep)
        assertEquals(20, TargetSleepAsk(SleepKind.AFTER_TIME, 60).fadeSeconds)

        val old = """{"target":{"id":"tv","label":"LG TV","kind":"TV"}}"""
        assertNull(TargetsJson.decodeFromString(TargetState.serializer(), old).sleep)
        val reporting = TargetState(
            Target("tv", "LG TV", TargetKind.TV),
            sleep = TargetSleep(SleepKind.AFTER_TIME, remainingMs = 5_000, fadeSeconds = 20, fading = true),
        )
        val back = TargetsJson.decodeFromString(
            TargetState.serializer(),
            TargetsJson.encodeToString(TargetState.serializer(), reporting),
        )
        assertEquals(reporting.sleep, back.sleep)
    }

    @Test
    fun `the wake control survives the wire`() {
        val text = TargetsJson.encodeToString(TargetControl.serializer(), TargetControl(TargetAction.WAKE))

        assertEquals(TargetAction.WAKE, TargetsJson.decodeFromString(TargetControl.serializer(), text).action)
    }
}
