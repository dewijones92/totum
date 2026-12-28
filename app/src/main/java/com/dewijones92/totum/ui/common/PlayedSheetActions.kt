package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.PlayState

internal data class PlayedSheetActions(val markPlayed: Boolean, val markUnplayed: Boolean) {
    companion object {
        fun forState(state: PlayState): PlayedSheetActions = when (state) {
            PlayState.Unplayed -> PlayedSheetActions(markPlayed = true, markUnplayed = false)
            is PlayState.InProgress -> PlayedSheetActions(markPlayed = true, markUnplayed = true)
            PlayState.Played -> PlayedSheetActions(markPlayed = false, markUnplayed = true)
        }

        fun forStates(states: Collection<PlayState>): PlayedSheetActions {
            if (states.isEmpty()) return PlayedSheetActions(markPlayed = true, markUnplayed = false)
            return PlayedSheetActions(
                markPlayed = states.any { it !is PlayState.Played },
                markUnplayed = states.any { it != PlayState.Unplayed },
            )
        }
    }
}
