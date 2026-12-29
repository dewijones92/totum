package com.dewijones92.totum.playback

import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.data.network.LinkTrouble
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AWeakLinkStepsThePictureDownBeforeTheSoundTest {

    private val failures = MutableSharedFlow<StreamFailure>(extraBufferCapacity = 8)
    private val rungs = mutableListOf<String>()
    private val troubles = mutableListOf<LinkTrouble>()
    private var movedOn = 0

    private var health = LinkQuality.WEAK
    private var diskHasIt = false
    private var aLowerHeightExists = true
    private var sabrWorks = false
    private var soundAvailable = true

    private fun TestScope.recovery(): StreamRecovery = StreamRecovery(
        failures = failures,
        jumps = JumpsDuringRestarts(),
        onSabrStalled = {},
        replay = { true },
        nothingIsLeft = { movedOn++ },
        playWithoutTheStream = { at ->
            if (diskHasIt) rungs += "disk@$at"
            diskHasIt
        },
        linkQuality = { health },
        playOneHeightLower = { at ->
            if (aLowerHeightExists) rungs += "lower@$at"
            aLowerHeightExists
        },
        noteTrouble = { troubles += it },
        playOverSabr = { at ->
            if (sabrWorks) rungs += "sabr@$at"
            sabrWorks
        },
        playWithoutThePicture = { at ->
            if (soundAvailable) rungs += "sound@$at"
            soundAvailable
        },
        awaitNetwork = {},
        scope = backgroundScope,
        backoffMs = 0,
    ).also { it.start() }

    private fun refused(at: Long) =
        StreamFailure(MediaItemId("jNQXAC9IVRw"), positionMs = at, reason = StreamFailure.Reason.Rejected)

    private suspend fun TestScope.failTwice(at: Long) {
        repeat(2) {
            failures.emit(refused(at))
            runCurrent()
        }
    }

    @Test
    fun `on a weak link a failed stream steps the picture down and keeps the place`() = runTest {
        recovery()
        runCurrent()

        failTwice(at = 754_000)

        assertEquals(listOf("lower@754000"), rungs)
        assertEquals(0, movedOn)
    }

    @Test
    fun `the step down comes after the disk and before SABR and the sound`() = runTest {
        diskHasIt = true
        recovery()
        runCurrent()
        failTwice(at = 5_000)
        assertEquals("the disk copy still wins", listOf("disk@5000"), rungs)

        rungs.clear()
        diskHasIt = false
        sabrWorks = true
        failTwice(at = 5_000)
        assertEquals("a lower height beats SABR on a weak link", listOf("lower@5000"), rungs)
    }

    @Test
    fun `on a good link the picture is not stepped down`() = runTest {
        health = LinkQuality.GOOD
        sabrWorks = true
        recovery()
        runCurrent()

        failTwice(at = 5_000)

        assertEquals(listOf("sabr@5000"), rungs)
    }

    @Test
    fun `with no lower height on offer the ladder carries on to SABR then the sound`() = runTest {
        aLowerHeightExists = false
        recovery()
        runCurrent()

        failTwice(at = 754_000)

        assertEquals(listOf("sound@754000"), rungs)
    }

    @Test
    fun `a stuck point steps down once, then the sound is still reachable`() = runTest {
        recovery()
        runCurrent()

        failTwice(at = 754_000)
        failures.emit(refused(754_000))
        runCurrent()
        failures.emit(refused(754_000))
        runCurrent()

        assertEquals(listOf("lower@754000", "sound@754000"), rungs)
    }

    @Test
    fun `an unreachable stream is reported to the network health, a refusal is not`() = runTest {
        recovery()
        runCurrent()

        failures.emit(refused(5_000))
        runCurrent()
        assertEquals("a 403 says nothing about the link", emptyList<LinkTrouble>(), troubles)

        failures.emit(
            StreamFailure(MediaItemId("jNQXAC9IVRw"), positionMs = 5_000, reason = StreamFailure.Reason.Unreachable),
        )
        runCurrent()
        assertEquals(listOf(LinkTrouble.STREAM_UNREACHABLE), troubles)
    }
}
