package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A TV that was picked by a slip, and how it goes off again. */
@OptIn(ExperimentalCoroutinesApi::class)
class PickedByAccidentTest {

    private val phone = PhoneByASleepyTv()
    private val pi = phone.pi
    private val targets = phone.targets

    private suspend fun TestScope.after(ms: Long) {
        advanceTimeBy(ms)
        targets.refresh("test")
    }

    private suspend fun TestScope.pickedAndLeftAgain() {
        targets.refresh("test")
        phone.pickTheTv()
        phone.answer(WakeAnswer.WAKE)
        assertEquals(listOf("WAKE"), pi.sent)
        after(LEFT_AFTER_MS)
        targets.choosePhone()
    }

    @Test
    fun `picked, left again, and awake only after that - the way back shows at once and still works`() =
        phone.test.runTest {
            pickedAndLeftAgain()

            assertNull("the phone is chosen again", targets.selected.value)
            assertEquals("offered while it is still coming on", listOf(TV), phone.offered)
            assertTrue("and it says it is not awake yet", !phone.wayBack.woken.value.single().awake)

            pi.tv = pi.tv.copy(power = TargetPower.ON)
            after(AWAKE_AFTER_MS - LEFT_AFTER_MS)

            assertEquals("offered though another device is chosen", listOf(TV), phone.offered)
            assertTrue(phone.wayBack.woken.value.single().awake)

            targets.switchOff(TV)

            assertEquals(listOf("WAKE", "SWITCH_OFF"), pi.sent)
            assertEquals(TargetPower.ASLEEP, targets.targets.value.single().power)
            assertEquals(emptyList<String>(), phone.offered)
            assertEquals(OperationEnd.Done(1), phone.ended.last { it.kind == OperationKind.SWITCH_OFF_TARGET }.end)
        }

    @Test
    fun `switched off again while it is still coming on, it is told at once and nothing is offered twice`() =
        phone.test.runTest {
            pickedAndLeftAgain()

            targets.switchOff(TV)

            assertEquals(listOf("WAKE", "SWITCH_OFF"), pi.sent)
            assertEquals(emptyList<String>(), phone.offered)
            after(AWAKE_AFTER_MS)
            assertEquals("no later look wakes it", listOf("WAKE", "SWITCH_OFF"), pi.sent)
        }

    @Test
    fun `while it is chosen and still coming on, nothing is offered, and once it is awake it is`() =
        phone.test.runTest {
            targets.refresh("test")
            phone.pickTheTv()
            phone.answer(WakeAnswer.WAKE)
            after(LEFT_AFTER_MS)
            assertEquals(emptyList<String>(), phone.offered)

            pi.tv = pi.tv.copy(power = TargetPower.ON)
            after(LEFT_AFTER_MS)

            assertEquals(listOf(TV), phone.offered)
        }

    @Test
    fun `a TV that does not say whether it is off keeps the way back, and the line says so`() = phone.test.runTest {
        pickedAndLeftAgain()
        pi.tv = pi.tv.copy(power = TargetPower.ON)
        after(LEFT_AFTER_MS)
        val unsure = "⚠️ The TV was asked to switch off, but it does not say whether it is off"
        pi.afterSwitchOff = { it.copy(problem = unsure) }

        targets.switchOff(TV)

        assertEquals(
            OperationEnd.NothingBecause(unsure),
            phone.ended.last { it.kind == OperationKind.SWITCH_OFF_TARGET }.end,
        )
        assertEquals(listOf(TV), phone.offered)
    }

    @Test
    fun `cancelling the wake on the progress strip takes it back`() = phone.test.runTest {
        targets.refresh("test")
        phone.pickTheTv()
        phone.answer(WakeAnswer.WAKE)
        after(LEFT_AFTER_MS)
        val waking = phone.operations.running.value.single { it.kind == OperationKind.WAKE_TARGET }

        phone.operations.cancel(waking.id)
        advanceTimeBy(LEFT_AFTER_MS)

        assertEquals(listOf("WAKE", "SWITCH_OFF"), pi.sent)
    }

    private companion object {
        const val LEFT_AFTER_MS = 8_000L
        const val AWAKE_AFTER_MS = 13_000L
    }
}
