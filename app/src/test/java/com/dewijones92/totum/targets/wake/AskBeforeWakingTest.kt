package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.treat.TreatContent
import com.dewijones92.totum.treat.playTreat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Every way to a device that sleeps, from a phone at home, away, and where it cannot tell. */
@OptIn(ExperimentalCoroutinesApi::class)
class AskBeforeWakingTest {

    private class Way(
        val name: String,
        val sends: String,
        val reason: WakeReason,
        val loaded: List<String> = listOf("a", "b"),
        val go: PhoneByASleepyTv.() -> Unit,
    )

    private val ways = listOf(
        Way("picked", "WAKE", WakeReason.Picked) { pickTheTv() },
        Way("the button on its page", "WAKE", WakeReason.Picked) { targets.command(TV, TargetAction.WAKE) },
        Way("Play on… with an item", "PLAY c", WakeReason.Plays("Episode c")) {
            targets.chooseToPlay(targets.options.value.first { it.id == TV })
            targets.take(listOf(sleepyItem("c")), QueueMode.PLAY, null, null)
        },
        Way("an item played while it is the chosen one", "PLAY c", WakeReason.Plays("Episode c")) {
            targets.restoreLastUsed(TV)
            targets.take(listOf(sleepyItem("c")), QueueMode.PLAY, null, null)
        },
        Way("added to an empty queue", "END c", WakeReason.Plays("Episode c"), loaded = emptyList()) {
            targets.restoreLastUsed(TV)
            targets.take(listOf(sleepyItem("c")), QueueMode.END, null, null)
        },
        Way("put next in an empty queue", "NEXT c", WakeReason.Plays("Episode c"), loaded = emptyList()) {
            targets.playNextOn(TV, TargetEntry(sleepyItem("c").toBackup()))
        },
        Way("Play on its page", "PLAY", WakeReason.Plays("Episode a")) { targets.command(TV, TargetAction.PLAY) },
        Way("Next", "NEXT", WakeReason.Plays("Episode b")) { targets.command(TV, TargetAction.NEXT) },
        Way("Previous", "PREVIOUS", WakeReason.Plays("Episode a")) { targets.command(TV, TargetAction.PREVIOUS) },
        Way("a tap on an item of its queue", "JUMP", WakeReason.Plays("Episode b")) {
            targets.act(TV, TargetControl(TargetAction.JUMP, itemId = "b"))
        },
        Way("shown on it from the photo viewer", "REPLACE c", WakeReason.Plays("Episode c")) {
            test.backgroundScope.launch { targets.playOnly(TV, listOf(sleepyItem("c")), null, "a photo") }
        },
        Way("play this one now", "EDIT", WakeReason.Plays("Episode b")) {
            targets.act(TV, TargetControl(TargetAction.EDIT, edit = QueueEdit.PlayInstead("b")))
        },
    )

    private fun eachWay(atHome: Boolean?, check: suspend PhoneByASleepyTv.(Way) -> Unit) = ways.forEach { way ->
        val phone = PhoneByASleepyTv(SleepyTv(way.loaded), atHome)
        phone.test.runTest {
            phone.targets.refresh("test")
            way.go(phone)
            phone.check(way)
        }
    }

    @Test
    fun `surely at home nothing is asked, and every way goes out at once`() = eachWay(atHome = true) { way ->
        assertNull(way.name, question)
        assertEquals(way.name, listOf(way.sends), pi.sent)
    }

    @Test
    fun `away, or where it cannot tell, every way asks first, says what would play, and sends nothing`() =
        listOf(false, null).forEach { atHome ->
            eachWay(atHome) { way ->
                val asked = checkNotNull(question) { "${way.name} asked nothing" }
                assertEquals(way.name, "The TV", asked.device)
                assertEquals(way.name, way.reason, asked.reason)
                assertEquals(way.name, atHome, asked.atHome)
                assertEquals(way.name, emptyList<String>(), pi.sent)
            }
        }

    @Test
    fun `Wake it sends what was asked for, once, with no second question`() = eachWay(atHome = false) { way ->
        answer(WakeAnswer.WAKE)

        assertNull(way.name, question)
        assertEquals(way.name, listOf(way.sends), pi.sent)
    }

    @Test
    fun `only its queue wakes nothing, neither now nor by the next look, and plays nothing on the phone`() =
        eachWay(atHome = false) { way ->
            answer(WakeAnswer.ONLY_OPEN)
            targets.refresh("the next look")

            assertEquals(way.name, emptyList<String>(), pi.sent)
            assertEquals(way.name, TargetPower.ASLEEP, targets.targets.value.single().power)
            assertEquals("${way.name}: its queue is the one in view", TV, targets.selected.value)
            assertEquals(way.name, emptyList<String>(), playedHere)
            assertNull(way.name, question)
            assertNull(way.name, targets.problem.value)
        }

    @Test
    fun `with a child nobody is asked and nothing wakes, and a line says so`() = ways.forEach { way ->
        val phone = PhoneByASleepyTv(SleepyTv(way.loaded)).apply { childHasIt = true }
        phone.test.runTest {
            phone.targets.refresh("test")
            way.go(phone)

            assertNull(way.name, phone.question)
            assertEquals(way.name, emptyList<String>(), phone.pi.sent)
            assertEquals(way.name, listOf("not with a child: The TV"), phone.told)
        }
    }

    @Test
    fun `with no page to ask on nothing wakes, and a line says so`() {
        val phone = PhoneByASleepyTv(SleepyTv(listOf("a", "b")), somebodyLooks = false)
        phone.test.runTest {
            phone.targets.refresh("test")
            phone.targets.command(TV, TargetAction.PLAY)
            advanceTimeBy(WakeGate.PAGE_OPENS_WITHIN_MS + 1)

            assertEquals(emptyList<String>(), phone.pi.sent)
            assertEquals(listOf("nobody to ask about The TV"), phone.told)
        }
    }

    @Test
    fun `what somebody set up to happen by itself asks nothing`() {
        val phone = PhoneByASleepyTv()
        phone.test.runTest {
            phone.targets.refresh("test")
            val treat = TreatContent("A treat", listOf(sleepyItem("c")), null, null)
            phone.targets.playTreat(TV, treat, TargetSleepAsk(SleepKind.AFTER_TIME, seconds = 60))

            assertNull(phone.question)
            assertEquals(listOf("REPLACE c"), phone.pi.sent)
        }
    }

    @Test
    fun `a file of this phone that no device can fetch from here is refused before anything is asked or woken`() {
        val file = PhoneMediaEntry(
            kind = PhoneMediaKind.VIDEO,
            key = PhoneMediaIds.keyOf("42", "/storage/emulated/0/Movies/a.mp4"),
            title = "a",
            path = "/storage/emulated/0/Movies/a.mp4",
            uri = "content://media/external/video/media/42",
        ).toPlayableOrNull()!!
        val phone = PhoneByASleepyTv()
        phone.test.runTest {
            phone.targets.refresh("test")
            phone.targets.restoreLastUsed(TV)
            phone.targets.take(listOf(sleepyItem("c"), file), QueueMode.PLAY, null, null)

            assertNull(phone.question)
            assertEquals(emptyList<String>(), phone.pi.sent)
            assertEquals(emptyList<String>(), phone.offered)
            assertEquals("it plays here instead", listOf("c", file.item.id.value), phone.playedHere)
        }
    }

    @Test
    fun `what starts nothing is sent without a question, also to a device that sleeps`() {
        val phone = PhoneByASleepyTv(SleepyTv(listOf("a", "b")))
        phone.test.runTest {
            phone.targets.refresh("test")
            listOf(TargetAction.PAUSE, TargetAction.STOP, TargetAction.SWITCH_OFF)
                .forEach { phone.targets.command(TV, it) }
            phone.targets.playNextOn(TV, TargetEntry(sleepyItem("c").toBackup()))

            assertNull(phone.question)
            assertEquals(listOf("PAUSE", "STOP", "SWITCH_OFF", "NEXT c"), phone.pi.sent)
        }
    }

    @Test
    fun `a stick that is on wakes the TV it is shown on, so that is asked about by the TV's name`() {
        val phone = PhoneByASleepyTv(SleepyTv(listOf("a", "b")))
        phone.pi.tv = phone.pi.tv.copy(power = TargetPower.ON, alsoWakes = "The big TV")
        phone.test.runTest {
            phone.targets.refresh("test")
            phone.targets.command(TV, TargetAction.PLAY)

            assertEquals("The big TV", phone.question?.device)
            assertEquals(emptyList<String>(), phone.pi.sent)
        }
    }

    @Test
    fun `Cancel after a pick goes back to what was chosen before, with or without an item`() =
        ways.filter { it.name == "picked" || it.name.startsWith("Play on…") }.forEach { way ->
            val phone = PhoneByASleepyTv(SleepyTv(way.loaded))
            phone.test.runTest {
                phone.targets.refresh("test")
                way.go(phone)
                assertEquals("its queue is open behind the question", TV, phone.targets.selected.value)
                phone.answer(WakeAnswer.CANCEL)

                assertNull(way.name, phone.targets.selected.value)
                assertEquals(way.name, emptyList<String>(), phone.pi.sent)
                assertEquals(way.name, emptyList<String>(), phone.playedHere)
            }
        }

    @Test
    fun `Cancel of a play on a device chosen long ago leaves it chosen`() {
        val phone = PhoneByASleepyTv(SleepyTv(listOf("a")))
        phone.test.runTest {
            phone.targets.refresh("test")
            phone.targets.restoreLastUsed(TV)
            phone.targets.command(TV, TargetAction.PLAY)
            phone.answer(WakeAnswer.CANCEL)

            assertEquals(TV, phone.targets.selected.value)
        }
    }

    @Test
    fun `an old picture of the devices is read again before something starts`() {
        val phone = PhoneByASleepyTv(SleepyTv(listOf("a")))
        phone.pi.tv = phone.pi.tv.copy(power = TargetPower.ON)
        phone.test.runTest {
            phone.targets.refresh("test")
            phone.pi.tv = phone.pi.tv.copy(power = TargetPower.ASLEEP)
            advanceTimeBy(A_MINUTE_MS)
            phone.targets.command(TV, TargetAction.PLAY)

            assertEquals("The TV", phone.question?.device)
            assertEquals(emptyList<String>(), phone.pi.sent)
        }
    }

    private companion object {
        const val A_MINUTE_MS = 60_000L
    }
}
