package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Answer
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Effort
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.played
import org.junit.Assert.assertEquals
import org.junit.Test

class HowItIsGoingTest {
    private fun clip(id: String) = Clip(WordId(id), Language.WELSH)

    @Test
    fun `when it was played is said in plain words`() {
        val said = listOf(null, 100L, 99L, 98L, 94L, 93L).map { playedWhen(it, today = 100L) }
        assertEquals(
            listOf(
                R.string.kids_played_never,
                R.string.kids_played_today,
                R.string.kids_played_yesterday,
                R.string.kids_played_week,
                R.string.kids_played_week,
                R.string.kids_played_before,
            ),
            said,
        )
    }

    @Test
    fun `every word stands on one shelf`() {
        val effort = Effort(
            answers = listOf(Answer(clip("dog"), true), Answer(clip("duck"), false), Answer(clip("duck"), false)),
            heard = setOf(clip("cat")),
        )
        val progress = Progress()
            .played(ListenRound(Language.WELSH, emptyList()), effort, day = 1)
            .practising(clip("milk"), true)
        val shelves = listOf("dog", "duck", "cat", "milk", "train").map { shelfOf(clip(it), progress) }
        val expected = listOf(
            WordShelf.FOUND,
            WordShelf.AGAIN,
            WordShelf.HEARD,
            WordShelf.PRACTISED,
            WordShelf.TO_COME,
        )
        assertEquals(expected, shelves)
    }
}
