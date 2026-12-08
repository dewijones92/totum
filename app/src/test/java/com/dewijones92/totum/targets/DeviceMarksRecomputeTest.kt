package com.dewijones92.totum.targets

import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceMarksRecomputeTest {

    private val phone = MutableSharedFlow<PhoneNow?>()
    private var recomputes = 0

    private fun inputs() = DeviceMarkInputs(
        targets = MutableStateFlow(emptyList<TargetState>()),
        atHome = MutableStateFlow(true),
        options = MutableStateFlow(emptyList<PlayOnOption>()),
        colours = MutableStateFlow(emptyMap<String, Long>()),
        phone = phone,
        playedOn = MutableStateFlow(emptyMap<String, PlayedOn>()),
    )

    private fun kotlinx.coroutines.test.TestScope.collecting() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            deviceMarksFlow(inputs()) { _, _, _, _, _ ->
                recomputes++
                emptyMap()
            }.collect()
        }
    }

    @Test
    fun `a position tick that changes neither the phone's item nor its state recomputes nothing`() = runTest {
        collecting()

        repeat(TICKS) { phone.emit(PhoneNow("a", playing = true)) }

        assertEquals("recomputes after $TICKS equal phone readings", 1, recomputes)
    }

    @Test
    fun `a change of item or of playing state recomputes the marks once each`() = runTest {
        collecting()

        phone.emit(PhoneNow("a", playing = true))
        phone.emit(PhoneNow("a", playing = true))
        phone.emit(PhoneNow("a", playing = false))
        phone.emit(PhoneNow("b", playing = false))
        phone.emit(PhoneNow("b", playing = false))
        phone.emit(null)

        assertEquals(4, recomputes)
    }

    private companion object {
        const val TICKS = 20
    }
}
