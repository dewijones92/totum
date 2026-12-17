package com.dewijones92.totum.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnaskedRewindTest {

    @Suppress("LongParameterList")
    private fun jump(
        reason: Int = Player.DISCONTINUITY_REASON_INTERNAL,
        fromMs: Long = 618_306,
        toMs: Long = 0,
        sameItem: Boolean = true,
        live: Boolean = false,
        seekable: Boolean = true,
    ) = UnaskedRewind.kindOf(reason, fromMs, toMs, sameItem, live, seekable)

    private fun adjusted(
        fromMs: Long = 629_856,
        toMs: Long = 0,
        sameItem: Boolean = true,
        live: Boolean = false,
        seekable: Boolean = true,
    ) = jump(Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT, fromMs, toMs, sameItem, live, seekable)

    @Test
    fun `the player jumping to the start of the same item by itself is put back`() {
        assertEquals(UnaskedRewind.Kind.INTERNAL, jump())
        assertEquals(UnaskedRewind.Kind.INTERNAL, jump(fromMs = 1_183_063, toMs = 0))
    }

    @Test
    fun `a seek, a new item, live or a jump that is not to the start are left alone`() {
        assertNull("asked for, by the person or the app", jump(reason = Player.DISCONTINUITY_REASON_SEEK))
        assertNull("auto-advance", jump(reason = Player.DISCONTINUITY_REASON_AUTO_TRANSITION))
        assertNull("another item", jump(sameItem = false))
        assertNull("a live window moves on its own", jump(live = true))
        assertNull("barely started, nothing to lose", jump(fromMs = 3_000))
        assertNull("not back to the start", jump(toMs = 300_000))
    }

    @Test
    fun `the internal kind does not depend on the item being seekable`() {
        assertEquals(UnaskedRewind.Kind.INTERNAL, jump(seekable = false))
    }

    @Test
    fun `a resume rewind the player adjusted to the start of a seekable item is put back`() {
        assertEquals(UnaskedRewind.Kind.SEEK_ADJUSTMENT, adjusted(fromMs = 629_856))
        assertEquals(UnaskedRewind.Kind.SEEK_ADJUSTMENT, adjusted(fromMs = 2_303_769))
        assertEquals(UnaskedRewind.Kind.SEEK_ADJUSTMENT, adjusted(fromMs = 1_828_877))
        assertEquals(UnaskedRewind.Kind.SEEK_ADJUSTMENT, adjusted(toMs = 1_000))
    }

    @Test
    fun `a seek adjustment is left alone off a seekable item, past the first second, near the start, live or new`() {
        assertNull(
            "an item that cannot seek really does go to 0, and putting it back would loop",
            adjusted(seekable = false),
        )
        assertNull("landed past the first second", adjusted(toMs = 1_001))
        assertNull("aimed under 5 s in, nothing to lose", adjusted(fromMs = 4_999))
        assertNull("another item", adjusted(sameItem = false))
        assertNull("a live window moves on its own", adjusted(live = true))
        assertNull(
            "a plain seek to the start is asked for",
            jump(reason = Player.DISCONTINUITY_REASON_SEEK, fromMs = 629_856),
        )
    }
}
