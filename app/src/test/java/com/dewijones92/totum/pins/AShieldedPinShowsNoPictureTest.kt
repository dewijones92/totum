package com.dewijones92.totum.pins

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.NoShield
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AShieldedPinShowsNoPictureTest {

    private val picture = "https://i.ytimg.com/vi/theFinal001/hq.jpg"
    private val match = Pin.of(
        PlayableItem(
            MediaItem(
                id = MediaItemId("theFinal001"),
                sourceId = SourceId("ytfeed:SUBSCRIPTIONS"),
                title = "A beats B",
                publishedAt = null,
                duration = null,
                author = "A tennis channel",
                thumbnailUrl = HttpUrl.of(picture),
            ),
            PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=theFinal001")),
        ),
    )
    private val hidesTennis = object : ItemShield {
        override fun face(item: MediaItem): ItemFace {
            val hidden = item.author == "A tennis channel"
            return ItemFace(item.title, item.thumbnailUrl, item.duration, blurThumbnail = hidden, shielded = hidden)
        }
    }

    @Test
    fun `an icon for a shielded video asks for no picture`() {
        assertNull(match.artUrlThrough(hidesTennis))
    }

    @Test
    fun `an icon for any other video, or for an album, keeps its picture`() {
        assertEquals(picture, match.artUrlThrough(NoShield))
        assertEquals("https://art/x", Pin.Album("MPREb_x", "Recital", "https://art/x").artUrlThrough(hidesTennis))
    }
}
