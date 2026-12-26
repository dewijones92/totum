package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.PlayedFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayedFromWordsTest {

    @Test
    fun `each place says where the sound is coming from`() {
        assertEquals("📱 Playing from the copy on this phone", PlayedFrom.PHONE.words())
        assertEquals("🏠 Playing from the Pi", PlayedFrom.PI.words())
        assertEquals("🌐 Streaming", PlayedFrom.STREAM.words())
    }

    @Test
    fun `every place starts with its emoji so the state reads at a glance`() {
        PlayedFrom.entries.forEach { assertTrue(it.words().first().code > 0x2000) }
    }
}
