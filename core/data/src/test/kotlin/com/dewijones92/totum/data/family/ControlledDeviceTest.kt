package com.dewijones92.totum.data.family

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlledDeviceTest {
    private val player = PretendPlayer()
    private val device = ControlledDevice(player)
    private val start = player.ids

    private fun control(action: TargetAction, itemId: String? = null, positionMs: Long? = null) =
        device.carryOut(TargetControl(action, itemId = itemId, positionMs = positionMs))

    private fun edit(edit: QueueEdit, saw: String? = null) =
        device.carryOut(TargetControl(TargetAction.EDIT, edit = edit, playingId = saw))

    private fun send(mode: QueueMode, vararg items: PlayableItem) =
        device.carryOut(TargetQueueRequest(items.map { it.toBackup() }, mode)).outcome

    private fun item(id: String, handle: PlayHandle = PlayHandle.Podcast()) =
        QueueEditCases.playable(id).copy(handle = handle)

    private fun silent() {
        player.state.value = player.now().copy(playing = false)
    }

    private fun game(through: String? = null) {
        player.state.value = player.now().copy(playing = false, gameOpen = true, through = through)
    }

    @Test
    fun `every edit in the shared table ends as it does on the device itself and on the Pi`() {
        QueueEditCases.all.forEach { case ->
            val player = PretendPlayer()

            val outcome = ControlledDevice(player).carryOut(TargetControl(TargetAction.EDIT, edit = case.edit))

            assertEquals(case.name, FamilyOutcome.DONE, outcome)
            assertEquals(case.name, case.order, player.ids)
            assertEquals("${case.name}: playing", case.playing, player.current)
        }
    }

    @Test
    fun `the buttons of the player do what they say`() {
        control(TargetAction.PAUSE)
        assertFalse(player.now().playing)
        control(TargetAction.PLAY)
        assertTrue(player.now().playing)
        control(TargetAction.NEXT)
        assertEquals("b2", player.current)
        control(TargetAction.PREVIOUS)
        assertEquals("b1", player.current)
        control(TargetAction.JUMP, itemId = "e")
        assertEquals("e", player.current)
        control(TargetAction.SEEK, positionMs = 42_000)
        assertEquals(42_000L, player.now().positionMs)
        control(TargetAction.STOP)
        assertFalse(player.now().playing)
        assertEquals(start, player.ids)
    }

    @Test
    fun `an order for a list that has changed since does nothing`() {
        assertEquals(FamilyOutcome.STALE, control(TargetAction.JUMP, itemId = "gone"))
        assertEquals(FamilyOutcome.STALE, control(TargetAction.SEEK, itemId = "a", positionMs = 1))
        assertEquals(FamilyOutcome.STALE, edit(QueueEdit.PlayInstead("e"), saw = "a"))

        assertEquals(start, player.ids)
        assertEquals("b1", player.current)
        assertEquals(5_000L, player.now().positionMs)
        assertTrue(player.sounds.isEmpty())
    }

    @Test
    fun `adding and reordering start no sound on a device that is paused, and play does`() {
        silent()

        listOf(QueueMode.NEXT, QueueMode.END).forEach { send(it, item("new-$it")) }
        edit(QueueEdit.Move("e", "a", after = false))
        edit(QueueEdit.Remove(listOf("c")))
        assertTrue("${player.sounds}", player.sounds.isEmpty())
        assertFalse(player.now().playing)

        send(QueueMode.PLAY, item("now"))
        assertEquals(listOf("now"), player.sounds)
    }

    @Test
    fun `adding to an empty queue starts nothing either`() {
        val empty = PretendPlayer(QueueSnapshot()).also { it.pause() }

        ControlledDevice(empty).carryOut(TargetQueueRequest(listOf(item("x").toBackup()), QueueMode.END))

        assertEquals(listOf("x"), empty.ids)
        assertTrue(empty.sounds.isEmpty())
    }

    @Test
    fun `while a game is open what is played waits as the next item, and starts nothing when the game closes`() {
        game()

        assertEquals(FamilyOutcome.WAITS_FOR_THE_GAME, send(QueueMode.PLAY, item("new")))
        assertEquals("a b1 new b2 c d1 d2 e".split(' '), player.ids)
        assertEquals(FamilyOutcome.WAITS_FOR_THE_GAME, control(TargetAction.JUMP, itemId = "e"))
        assertEquals("a b1 e new b2 c d1 d2".split(' '), player.ids)
        listOf(TargetAction.PLAY, TargetAction.NEXT, TargetAction.PREVIOUS).forEach {
            assertEquals("nothing to put next: $it", FamilyOutcome.NOT_DURING_A_GAME, control(it))
        }
        assertEquals(FamilyOutcome.WAITS_FOR_THE_GAME, edit(QueueEdit.PlayInstead("c")))
        assertEquals(FamilyOutcome.NOT_DURING_A_GAME, control(TargetAction.JUMP, itemId = player.current))
        assertEquals(FamilyOutcome.NOT_DURING_A_GAME, edit(QueueEdit.ShuffleAndPlayGroup("group:d", seed = 1)))
        player.state.value = player.now().copy(gameOpen = false)

        assertTrue("${player.sounds}", player.sounds.isEmpty())
        assertFalse(player.now().playing)
        assertEquals("b1", player.current)
    }

    @Test
    fun `while a game is open pause and changes to the list still work, and music in another room too`() {
        game()
        assertEquals(FamilyOutcome.DONE, control(TargetAction.PAUSE))
        assertEquals(FamilyOutcome.DONE, edit(QueueEdit.Remove(listOf("c"))))

        game(through = "The speaker")
        assertEquals(FamilyOutcome.DONE, control(TargetAction.JUMP, itemId = "e"))
        assertEquals(listOf("e"), player.sounds)
    }

    @Test
    fun `a file on the phone is not looked for here, and what nothing else is left of is refused`() {
        send(QueueMode.END, item("x", PlayHandle.Podcast(localPath = "/phone/x.mp3")))
        assertEquals(PlayHandle.Podcast(), player.now().queue.entries.last().item.handle)

        assertEquals(FamilyOutcome.NOTHING_PLAYABLE, send(QueueMode.PLAY, item("y", PlayHandle.LocalVideo("/phone/y"))))
        assertTrue(player.sounds.isEmpty())
    }

    @Test
    fun `a file only this device has can be played next or now from its row on the phone`() {
        val here = PlayHandle.LocalVideo("/tablet/film.mp4")
        val rows = listOf(item("a"), item("b"), item("own", here)).map { QueueEntry(it) }
        val own = PretendPlayer(QueueSnapshot(rows, currentIndex = 0))
        val row = item("own", here).forElsewhere().toBackup()

        val next = ControlledDevice(own).carryOut(TargetQueueRequest(listOf(row), QueueMode.NEXT))
        assertEquals(Arrived(FamilyOutcome.DONE, items = 1), next)
        assertEquals(listOf("a", "own", "b"), own.ids)
        assertEquals(here, own.now().queue.entries[1].item.handle)

        ControlledDevice(own).carryOut(TargetQueueRequest(listOf(row), QueueMode.PLAY))
        assertEquals("own", own.current)
        assertEquals(here, own.now().queue.current?.item?.handle)
    }

    @Test
    fun `a photo is not put in the queue, though the phone has an address for it`() {
        val photo = item(
            PhoneMediaIds.id(PhoneMediaKind.PHOTO, "1").value,
            PlayHandle.Podcast(audioUrl = HttpUrl.of("http://phone.test/1.jpg")),
        )

        assertEquals(FamilyOutcome.NOTHING_PLAYABLE, send(QueueMode.REPLACE, photo))
        assertEquals(start, player.ids)
        assertTrue(player.sounds.isEmpty())
    }

    @Test
    fun `only a file that is here and nowhere else is said to be only there`() {
        val id = PhoneMediaIds.id(PhoneMediaKind.AUDIO, "1").value
        val shared = PlayHandle.Podcast(audioUrl = HttpUrl.of("http://phone.test/1.mp3"))
        fun onlyThere(handle: PlayHandle, itemId: String = id): Boolean {
            val queue = QueueSnapshot(listOf(QueueEntry(item(itemId, handle))))
            val picture = FamilyPicture({ FamilyId("tablet", "Tablet") }, { 0L })
            return picture.of(ControlledNow(queue)).rows.entries.single().onlyThere
        }

        assertFalse("sent by the phone", onlyThere(shared))
        assertTrue("its own", onlyThere(PlayHandle.Podcast(localPath = "/tablet/1.mp3")))
        assertFalse("a download", onlyThere(PlayHandle.Podcast(localPath = "/tablet/x.mp3"), itemId = "x"))
    }

    @Test
    fun `it says how many came, not how many were sent`() {
        val sent = listOf(item("x"), item("y", PlayHandle.LocalVideo("/phone/y")), item("z"), item("x"))

        val arrived = device.carryOut(TargetQueueRequest(sent.map { it.toBackup() }, QueueMode.END))

        assertEquals(Arrived(FamilyOutcome.DONE, items = 2), arrived)
        assertEquals(start + listOf("x", "z"), player.ids)
    }

    @Test
    fun `a file only this device has is found again when the phone puts it back`() {
        val here = PlayHandle.LocalVideo("/tablet/film.mp4")
        val own = PretendPlayer(QueueSnapshot(listOf(QueueEntry(item("own", here)), QueueEntry(item("b")))))
        val device = ControlledDevice(own)

        device.carryOut(TargetControl(TargetAction.EDIT, edit = QueueEdit.Remove(listOf("own"))))
        val toldToThePhone = item("own", here).forElsewhere().toBackup()
        device.carryOut(TargetControl(TargetAction.EDIT, edit = QueueEdit.PutBack(toldToThePhone, at = 0)))

        assertEquals(listOf("own", "b"), own.ids)
        assertEquals(here, own.now().queue.entries.first().item.handle)
        assertEquals("", toldToThePhone.handle)
    }

    @Test
    fun `a path on this device that a phone makes up is not put in the queue`() {
        val madeUp = item("x", PlayHandle.LocalVideo("/tablet/private.mp4")).toBackup()

        assertEquals(FamilyOutcome.NOTHING_PLAYABLE, edit(QueueEdit.PutBack(madeUp, at = 0)))
        assertEquals(start, player.ids)
    }

    @Test
    fun `what cannot be done from afar yet changes nothing`() {
        listOf(TargetAction.VOLUME, TargetAction.SLEEP, TargetAction.REPEAT, TargetAction.WAKE).forEach {
            assertEquals(FamilyOutcome.NOT_FROM_AFAR, control(it))
        }
        assertEquals(start, player.ids)
    }
}
