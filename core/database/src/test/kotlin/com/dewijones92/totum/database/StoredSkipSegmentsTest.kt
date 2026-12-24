package com.dewijones92.totum.database

import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class StoredSkipSegmentsTest {

    @Test
    fun `a stored segment keeps its category, so a lookup that finds the same is unchanged`() {
        val found = listOf(
            SkipSegment(10.seconds, 42.5.seconds, SkipCategory.MUSIC_OFFTOPIC),
            SkipSegment(60.seconds, 75.seconds),
        )

        assertEquals(found, decodeSkipSegments(encodeSkipSegments(found)))
    }

    @Test
    fun `segments stored before categories were kept still read`() {
        val before = listOf(SkipSegment(10.seconds, 42.5.seconds), SkipSegment(60.seconds, 75.seconds))

        assertEquals(before, decodeSkipSegments("10000-42500,60000-75000"))
        assertEquals(emptyList<SkipSegment>(), decodeSkipSegments(""))
    }
}
