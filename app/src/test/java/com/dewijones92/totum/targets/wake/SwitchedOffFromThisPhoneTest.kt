package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a switch off asks, stops and leaves behind. */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchedOffFromThisPhoneTest {

    private val phone = PhoneByASleepyTv()
    private val pi = phone.pi
    private val targets = phone.targets

    private val stickThatPlays = TargetState(
        Target("stick", "The stick", TargetKind.TV),
        entries = listOf(TargetEntry(sleepyItem("film").toBackup())),
        at = 0,
        playing = true,
        shownOn = TV,
    )

    private suspend fun TestScope.after(ms: Long) {
        advanceTimeBy(ms)
        targets.refresh("test")
    }

    private suspend fun TestScope.wokenAndAwake() {
        targets.refresh("test")
        phone.pickTheTv()
        phone.answer(WakeAnswer.WAKE)
        pi.tv = pi.tv.copy(power = TargetPower.ON)
        after(A_WHILE_MS)
        assertEquals(listOf(TV), phone.offered)
    }

    @Test
    fun `a TV on which a stick plays is asked about first, from a list, from its page and from the way back`() =
        phone.test.runTest {
            wokenAndAwake()
            pi.others = listOf(stickThatPlays)
            targets.refresh("test")

            listOf(targets::switchOffFromAList, targets::switchOff).forEach { switchOff ->
                switchOff(TV)

                val asked = checkNotNull(targets.offQuestion.value)
                assertEquals("The TV", asked.label)
                assertEquals("Episode film", asked.playing)
                targets.answerOff(asked, yes = false)
                assertEquals(listOf("WAKE"), pi.sent)
            }

            targets.switchOff(TV)
            targets.answerOff(checkNotNull(targets.offQuestion.value), yes = true)
            assertEquals(listOf("WAKE", "SWITCH_OFF"), pi.sent)
        }

    @Test
    fun `what the page of the device itself shows as playing is not asked about there, and is from a list`() =
        phone.test.runTest {
            pi.tv = stickThatPlays.copy(target = pi.tv.target, shownOn = null, canSwitchOff = true)
            targets.refresh("test")

            targets.switchOffFromAList(TV)
            targets.answerOff(checkNotNull(targets.offQuestion.value), yes = false)
            assertEquals(emptyList<String>(), pi.sent)

            targets.switchOff(TV)
            assertNull(targets.offQuestion.value)
            assertEquals(listOf("SWITCH_OFF"), pi.sent)
        }

    @Test
    fun `cancelling a switch off on the progress strip gives the way back again`() = phone.test.runTest {
        wokenAndAwake()
        pi.switchesOffAfter = CompletableDeferred()
        targets.switchOff(TV)
        assertEquals("on its way", emptyList<String>(), phone.offered)

        val going = phone.operations.running.value.single { it.kind == OperationKind.SWITCH_OFF_TARGET }
        phone.operations.cancel(going.id)

        assertEquals(listOf(TV), phone.offered)
    }

    @Test
    fun `switched off while it was starting something, that does not play on the phone instead`() =
        phone.test.runTest {
            targets.refresh("test")
            targets.restoreLastUsed(TV)
            targets.take(listOf(sleepyItem("c")), QueueMode.PLAY, null, null)
            pi.tv = pi.tv.copy(playing = false, starting = true)
            phone.answer(WakeAnswer.WAKE)
            pi.tv = pi.tv.copy(playing = false, starting = true)

            pi.afterSwitchOff = { it.copy(power = TargetPower.ASLEEP, playing = false, starting = false) }
            targets.switchOff(TV)
            advanceTimeBy(A_WHILE_MS)

            assertEquals(emptyList<String>(), phone.playedHere)
            val sent = phone.ended.last { it.kind == OperationKind.SEND_TO_TARGET }
            assertEquals(OperationEnd.Cancelled(playing = false), sent.end)
        }

    @Test
    fun `a wake that the home server refused leaves no way back, and one with no clear answer does`() {
        val leftBehind = mapOf(
            HomeAnswer.No("not you", 403) to emptyList<String>(),
            HomeAnswer.No("gone") to listOf(TV),
        )
        leftBehind.forEach { (no, left) ->
            val phone = PhoneByASleepyTv()
            phone.test.runTest {
                phone.targets.refresh("test")
                phone.pi.refusal = no
                phone.targets.playNextOn(TV, stickThatPlays.entries.single())
                phone.answer(WakeAnswer.WAKE)

                assertEquals("$no", left, phone.wayBack.woken.value.map { it.id })
            }
        }
    }

    private suspend fun lookedAtAfter(state: TargetState, others: List<TargetState> = emptyList()): OnFor? {
        pi.tv = state
        pi.others = others
        return targets.whatItIsOnFor(TV)
    }

    @Test
    fun `some minutes later it is on for nothing only when nothing plays or starts on its screen`() =
        phone.test.runTest {
            val on = pi.tv.copy(power = TargetPower.ON)

            assertEquals(OnFor.NOTHING, lookedAtAfter(on))
            assertEquals(OnFor.SOMETHING, lookedAtAfter(on.copy(playing = true)))
            assertEquals(OnFor.SOMETHING, lookedAtAfter(on.copy(starting = true)))
            assertEquals(OnFor.SOMETHING, lookedAtAfter(on, listOf(stickThatPlays)))
            assertEquals(OnFor.NOT_ON, lookedAtAfter(on.copy(power = TargetPower.ASLEEP)))
            assertEquals(OnFor.NOT_ON, lookedAtAfter(on.copy(alsoWakes = "The big TV")))
        }

    @Test
    fun `the button of the notice switches off only soon after the tap, and only what nobody uses`() =
        phone.test.runTest {
            pi.tv = pi.tv.copy(power = TargetPower.ON)
            assertEquals(
                OffFromTheNotice.AskAgain,
                targets.switchOffFromItsNotice(TV, tappedMsAgo = A_TAP_COUNTS_FOR_MS + 1),
            )
            pi.others = listOf(stickThatPlays)
            assertEquals(OffFromTheNotice.InUse, targets.switchOffFromItsNotice(TV, tappedMsAgo = 0))
            assertEquals(emptyList<String>(), pi.sent)

            pi.others = emptyList()
            assertEquals(OffFromTheNotice.Off, targets.switchOffFromItsNotice(TV, tappedMsAgo = A_TAP_COUNTS_FOR_MS))
            assertEquals(listOf("SWITCH_OFF"), pi.sent)
            assertEquals("off already", OffFromTheNotice.Off, targets.switchOffFromItsNotice(TV, tappedMsAgo = 0))
            assertEquals(listOf("SWITCH_OFF"), pi.sent)
        }

    @Test
    fun `the button of the notice switches nothing off when it cannot be seen whether somebody uses it`() =
        phone.test.runTest {
            pi.tv = pi.tv.copy(power = TargetPower.ON, playing = true)
            pi.unseen = HomeAnswer.No("no answer in time")

            val came = targets.switchOffFromItsNotice(TV, tappedMsAgo = 0)

            assertEquals(OffFromTheNotice.NotOff("no answer in time"), came)
            assertEquals(emptyList<String>(), pi.sent)
        }

    private companion object {
        const val A_WHILE_MS = 8_000L
    }
}
