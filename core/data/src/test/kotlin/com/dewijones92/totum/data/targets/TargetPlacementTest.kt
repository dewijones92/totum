package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetPlacementTest {

    private val lg = Target("lg-tv", "LG TV", TargetKind.TV)
    private val bar = Target("bar", "Soundbar", TargetKind.SPEAKER)

    private fun entry(id: String, kind: MediaContentKind = MediaContentKind.STANDARD) = TargetEntry(
        PlayableItem(
            MediaItem(
                MediaItemId(id),
                SourceId("c"),
                "Film $id",
                publishedAt = null,
                duration = null,
                contentKind = kind,
            ),
            PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$id.mp3")),
        ).toBackup(),
    )

    private fun state(
        target: Target,
        item: String? = null,
        playing: Boolean = false,
        starting: Boolean = false,
        positionMs: Long = 0,
        durationMs: Long? = null,
        kind: MediaContentKind = MediaContentKind.STANDARD,
    ) = TargetState(
        target,
        entries = listOfNotNull(item?.let { entry(it, kind) }),
        at = if (item == null) -1 else 0,
        playing = playing,
        starting = starting,
        positionMs = positionMs,
        durationMs = durationMs,
    )

    @Test
    fun `an item playing on a device is on that device, playing`() {
        val on = TargetPlacement.itemsOnDevices(listOf(state(lg, "a", playing = true))).getValue("a")

        assertEquals(OnDevice(lg, OnDeviceState.PLAYING, 0), on)
    }

    @Test
    fun `an item still starting is starting, not playing`() {
        val on = TargetPlacement.itemsOnDevices(listOf(state(lg, "a", playing = true, starting = true)))

        assertEquals(OnDeviceState.STARTING, on.getValue("a").state)
    }

    @Test
    fun `a paused item part-way through is paused at where it stopped`() {
        val on = TargetPlacement.itemsOnDevices(
            listOf(state(bar, "a", positionMs = 2_470_000, durationMs = 5_400_000)),
        ).getValue("a")

        assertEquals(OnDevice(bar, OnDeviceState.PAUSED, 2_470_000), on)
    }

    @Test
    fun `a paused item with no length known is still in progress`() {
        val on = TargetPlacement.itemsOnDevices(listOf(state(bar, "a", positionMs = 90_000)))

        assertEquals(OnDeviceState.PAUSED, on.getValue("a").state)
    }

    @Test
    fun `a loaded item that has not begun is not in progress`() {
        assertNull(TargetPlacement.itemsOnDevices(listOf(state(bar, "a", positionMs = 0))).get("a"))
    }

    @Test
    fun `an item left at its very end is finished, not in progress`() {
        val finished = state(bar, "a", positionMs = 5_395_000, durationMs = 5_400_000)

        assertTrue(TargetPlacement.itemsOnDevices(listOf(finished)).isEmpty())
    }

    @Test
    fun `a live stream is never paused part-way`() {
        val live = state(bar, "a", positionMs = 90_000, kind = MediaContentKind.LIVE)

        assertTrue(TargetPlacement.itemsOnDevices(listOf(live)).isEmpty())
    }

    @Test
    fun `a device with nothing loaded holds nothing`() {
        assertTrue(TargetPlacement.itemsOnDevices(listOf(state(lg), state(bar))).isEmpty())
    }

    @Test
    fun `playing beats paused when two devices hold the same item`() {
        val on = TargetPlacement.itemsOnDevices(
            listOf(
                state(bar, "a", positionMs = 60_000),
                state(lg, "a", playing = true),
            ),
        )

        assertEquals(1, on.size)
        assertEquals(lg, on.getValue("a").target)
    }
}
