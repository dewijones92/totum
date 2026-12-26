package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayReasonTest {

    @Test
    fun `a play someone asked for is told from one the queue went on to by itself`() {
        val asked = ChosenWay.entries.map { PlayReason.Chosen(it) } +
            listOf(PlayReason.Previous(null), PlayReason.Explore(null), PlayReason.Radio("a station"))
        val byItself = listOf(
            PlayReason.Next(null),
            PlayReason.RepeatOne,
            PlayReason.RepeatGroup(null),
            PlayReason.RepeatQueue,
            PlayReason.RelatedAfterQueue(null),
            PlayReason.Radio("a station", carriedOn = true),
            PlayReason.NewUpload,
        )

        assertEquals(emptyList<PlayReason>(), asked.filter { it.wentOnByItself })
        assertEquals(emptyList<PlayReason>(), byItself.filterNot { it.wentOnByItself })
    }
}
