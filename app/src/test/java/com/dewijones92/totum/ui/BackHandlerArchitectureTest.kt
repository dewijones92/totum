package com.dewijones92.totum.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class BackHandlerArchitectureTest {

    @Test
    fun `only what is always in front hears Back without asking whether it is covered`() {
        val direct = File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && DIRECT in it.readText() }
            .map { it.name }
            .sorted()
            .toList()

        assertEquals(
            "A page that the player can cover uses PageBackHandler from ui/common",
            listOf(
                "ClockActivity.kt", "FullPlayer.kt", "FullscreenControlsSheet.kt", "KidLockedStage.kt",
                "KidsCornerStage.kt", "PadlockStage.kt", "PageBackHandler.kt", "RingActivity.kt",
                "ShortsReelScreen.kt", "SleepFarewellOverlay.kt", "TakeoverActivity.kt", "TotumDialog.kt",
            ),
            direct,
        )
    }

    private companion object {
        const val DIRECT = "import androidx.activity.compose.BackHandler"
    }
}
