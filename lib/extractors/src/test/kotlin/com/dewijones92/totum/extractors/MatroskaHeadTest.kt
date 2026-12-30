package com.dewijones92.totum.extractors

import com.dewijones92.totum.extractors.MkvBytes.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatroskaHeadTest {

    private fun headOf(layout: MkvBytes.Layout): MatroskaHead {
        val size = minOf(layout.bytes.size, MatroskaHead.WINDOW_BYTES)
        return MatroskaHead.read(layout.bytes, size)
    }

    @Test
    fun aTrackListAfterTheFirstClusterIsFoundFromTheSeekHead() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        assertEquals(MatroskaHead.TracksLate(layout.clusterAt, layout.tracksAt), headOf(layout))
    }

    @Test
    fun aTrackListBeforeTheFirstClusterNeedsNoDetour() {
        val layout = MkvBytes.layout(Order.TRACKS_FIRST)

        assertEquals(MatroskaHead.TracksFirst(layout.tracksAt), headOf(layout))
    }

    @Test
    fun aLateTrackListTheSeekHeadDoesNotNameIsUnreadable() {
        val verdict = headOf(MkvBytes.layout(Order.TRACKS_LAST_UNNAMED))

        assertTrue("$verdict", verdict is MatroskaHead.Unreadable && "no SeekHead names the Tracks" in verdict.why)
    }

    @Test
    fun aHeadCutShortBeforeAnyClusterIsUnreadable() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val verdict = MatroskaHead.read(layout.bytes, TRUNCATED_HEAD_BYTES)

        assertTrue("$verdict", verdict is MatroskaHead.Unreadable)
    }

    @Test
    fun aHeadCutShortIsNeedMoreWhileMoreBytesMayFollowAndUnreadableOnceTheyCannot() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val whileMoreMayFollow = MatroskaHead.read(layout.bytes, TRUNCATED_HEAD_BYTES, complete = false)
        val onceTheyCannot = MatroskaHead.read(layout.bytes, TRUNCATED_HEAD_BYTES, complete = true)

        assertEquals(MatroskaHead.NeedMore, whileMoreMayFollow)
        assertTrue("$onceTheyCannot", onceTheyCannot is MatroskaHead.Unreadable)
    }

    @Test
    fun aTrackListIsDecidedTheMomentItsIdIsSeenEvenIfTheRestOfTheHeadIsNotThereYet() {
        val layout = MkvBytes.layout(Order.TRACKS_FIRST)

        val verdict = MatroskaHead.read(layout.bytes, layout.tracksAt.toInt() + TRACKS_ID_BYTES, complete = false)

        assertEquals(MatroskaHead.TracksFirst(layout.tracksAt), verdict)
    }

    @Test
    fun aFirstClusterIsDecidedTheMomentItsIdIsSeen() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val verdict = MatroskaHead.read(layout.bytes, layout.clusterAt.toInt() + CLUSTER_ID_BYTES, complete = false)

        assertEquals(MatroskaHead.TracksLate(layout.clusterAt, layout.tracksAt), verdict)
    }

    @Test
    fun somethingThatIsNotMatroskaIsUnreadableWithoutWaitingForMoreBytes() {
        val verdict = MatroskaHead.read(ByteArray(WINDOW_OF_ZEROES) { 0x42 }, WINDOW_OF_ZEROES, complete = false)

        assertTrue("$verdict", verdict is MatroskaHead.Unreadable)
    }

    @Test
    fun somethingThatIsNotMatroskaIsUnreadable() {
        val verdict = MatroskaHead.read(ByteArray(WINDOW_OF_ZEROES), WINDOW_OF_ZEROES)

        assertTrue("$verdict", verdict is MatroskaHead.Unreadable)
    }

    @Test
    fun anEmptyHeadIsUnreadable() {
        assertTrue(MatroskaHead.read(ByteArray(0), 0) is MatroskaHead.Unreadable)
    }

    private companion object {
        const val TRACKS_ID_BYTES = 4
        const val CLUSTER_ID_BYTES = 4
        const val TRUNCATED_HEAD_BYTES = 90
        const val WINDOW_OF_ZEROES = 512
    }
}
