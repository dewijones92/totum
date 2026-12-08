package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class KindEmojiTest {

    @Test
    fun `each kind has its own emoji`() {
        assertEquals("🎵", KindEmoji.of(MediaContentKind.MUSIC))
        assertEquals("🔴", KindEmoji.of(MediaContentKind.LIVE))
        assertEquals("⏺️", KindEmoji.of(MediaContentKind.WAS_LIVE))
        assertEquals("📱", KindEmoji.of(MediaContentKind.SHORT))
        assertEquals("🎧", KindEmoji.of(MediaContentKind.AUDIOBOOK))
        assertEquals("📺", KindEmoji.of(MediaContentKind.STANDARD, isVideo = true))
        assertEquals("🎙️", KindEmoji.of(MediaContentKind.STANDARD, isVideo = false))
    }

    @Test
    fun `no two kinds share an emoji`() {
        val all = MediaContentKind.entries.map { KindEmoji.of(it) } + KindEmoji.of(MediaContentKind.STANDARD, false)

        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun `a group follows the kind its members share and falls back to the books when they differ or say nothing`() {
        assertEquals("🎵", KindEmoji.ofGroup(listOf(MediaContentKind.MUSIC, MediaContentKind.MUSIC)))
        assertEquals(KindEmoji.GROUP_FALLBACK, KindEmoji.ofGroup(listOf(MediaContentKind.MUSIC, MediaContentKind.LIVE)))
        assertEquals(KindEmoji.GROUP_FALLBACK, KindEmoji.ofGroup(listOf(MediaContentKind.MUSIC, null)))
        assertEquals(KindEmoji.GROUP_FALLBACK, KindEmoji.ofGroup(listOf(null, null)))
        assertEquals(KindEmoji.GROUP_FALLBACK, KindEmoji.ofGroup(emptyList()))
    }
}
