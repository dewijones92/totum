package com.dewijones92.totum.groups

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceGroupId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant

class GroupNewsLaneTest {

    private val members = listOf("a", "b", "c").map {
        MediaSource.VideoChannel(SourceId(it), it, HttpUrl.of("https://www.youtube.com/channel/UC$it"))
    }
    private val group = SourceGroup(SourceGroupId("travel"), "Travel", members)
    private val lanes = mutableListOf<Boolean>()
    private val news = GroupNews(
        InMemoryGroupNewsStore(),
        latest = {
            lanes += PoliteGate.onBackgroundLane()
            emptyList()
        },
        notify = { _, _ -> true },
        clock = { Instant.parse("2026-10-29T12:00:00Z") },
    )

    @Test
    fun `the check of every member runs on the background lane`() = runTest {
        news.check(listOf(group))
        news.check(listOf(group))

        assertEquals(listOf(true, true, true), lanes)
    }

    @Test
    fun `the lane does not leak to the caller once the check is over`() = runTest {
        news.check(listOf(group))

        assertFalse(PoliteGate.onBackgroundLane())
    }
}
