package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.PlayState
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayedSheetActionsTest {

    @Test
    fun `unplayed item offers mark as played and hides mark as unplayed`() {
        assertEquals(
            PlayedSheetActions(markPlayed = true, markUnplayed = false),
            PlayedSheetActions.forState(PlayState.Unplayed),
        )
    }

    @Test
    fun `in-progress item offers both mark as played and mark as unplayed`() {
        assertEquals(
            PlayedSheetActions(markPlayed = true, markUnplayed = true),
            PlayedSheetActions.forState(PlayState.InProgress(300_000L, 1_800_000L)),
        )
    }

    @Test
    fun `played item offers mark as unplayed and hides mark as played`() {
        assertEquals(
            PlayedSheetActions(markPlayed = false, markUnplayed = true),
            PlayedSheetActions.forState(PlayState.Played),
        )
    }

    @Test
    fun `multi-item pack offers mark as unplayed whenever any item has progress or is played`() {
        assertEquals(
            PlayedSheetActions(markPlayed = true, markUnplayed = false),
            PlayedSheetActions.forStates(listOf(PlayState.Unplayed, PlayState.Unplayed)),
        )
        assertEquals(
            PlayedSheetActions(markPlayed = true, markUnplayed = true),
            PlayedSheetActions.forStates(listOf(PlayState.Unplayed, PlayState.InProgress(60_000L, 600_000L))),
        )
        assertEquals(
            PlayedSheetActions(markPlayed = false, markUnplayed = true),
            PlayedSheetActions.forStates(listOf(PlayState.Played, PlayState.Played)),
        )
    }
}
