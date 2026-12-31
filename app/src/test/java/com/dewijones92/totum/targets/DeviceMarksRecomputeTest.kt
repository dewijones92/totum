package com.dewijones92.totum.targets

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.targets.PlayOn
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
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
        reachable = MutableStateFlow(emptyList<TargetState>()),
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

    @Test
    fun `away from home the item on a TV with its own line home is marked, for as long as home answers`() = runTest {
        fun playing(target: Target, id: String) = TargetState(
            target,
            entries = listOf(TargetEntry(PlayableItem(anItem(id), PlayHandle.Podcast()).toBackup())),
            at = 0,
            playing = true,
        )
        val far = playing(Target("far", "A test TV", TargetKind.TV, fromAnywhere = true, soundOnly = true), "a")
        val atHomeOnly = playing(Target("lg-tv", "LG TV", TargetKind.TV), "b")
        val listed = listOf(far, atHomeOnly)

        suspend fun marked(atHome: Boolean, homeAnswers: Boolean) = deviceMarksFlow(
            DeviceMarkInputs(
                reachable = reachableNow(
                    MutableStateFlow(listed),
                    MutableStateFlow(atHome),
                    MutableStateFlow(homeAnswers),
                ),
                options = MutableStateFlow(PlayOn.options(listed, atHome, homeAnswers)),
                colours = MutableStateFlow(emptyMap<String, Long>()),
                phone = MutableStateFlow<PhoneNow?>(null),
                playedOn = MutableStateFlow(emptyMap<String, PlayedOn>()),
            ),
        ).first().mapValues { it.value.deviceId }

        assertEquals(mapOf("a" to "far"), marked(atHome = false, homeAnswers = true))
        assertEquals(emptyMap<String, String>(), marked(atHome = false, homeAnswers = false))
        assertEquals(mapOf("a" to "far", "b" to "lg-tv"), marked(atHome = true, homeAnswers = true))
    }

    private fun anItem(id: String) =
        MediaItem(MediaItemId(id), SourceId("feed"), "Episode $id", publishedAt = null, duration = null)

    private companion object {
        const val TICKS = 20
    }
}
