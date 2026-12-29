package com.dewijones92.totum.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.dewijones92.totum.R
import com.dewijones92.totum.karaoke.PartsState
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.TrackVolumes
import com.dewijones92.totum.karaoke.TracksProblem
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SongVolumesSheetTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var looks = 0
    private var letGo = 0
    private var isThere by mutableStateOf(true)
    private var control by mutableStateOf(
        VolumesControl(
            now = TrackVolumes.AS_ON_THE_PAGE,
            changed = false,
            parts = SongPart.entries.toSet(),
            state = PartsState.Coming(0.4f),
            onLook = { looks++ },
            onSet = ::set,
            onLetGo = { letGo++ },
        ),
    )

    private fun set(volumes: TrackVolumes?) {
        control = control.copy(now = volumes ?: TrackVolumes.AS_ON_THE_PAGE, changed = volumes != null)
    }

    private fun text(id: Int, vararg with: Any) = compose.activity.getString(id, *with)

    private fun open() {
        compose.setContent { TotumTheme { if (isThere) SongVolumesTile(control) } }
        compose.onNodeWithText(text(R.string.karaoke_volumes)).performClick()
        compose.waitForIdle()
    }

    private fun turn(part: SongPart, to: Float) = compose.onNodeWithTag(SONG_VOLUME_TAG + part.name)
        .performSemanticsAction(SemanticsActions.SetProgress) { it(to) }

    @Test
    fun eachSliderTurnsItsOwnPartAndAllGoBackTogether() {
        open()
        assertEquals("a look fetches the parts", 1, looks)
        compose.onNodeWithText(text(R.string.karaoke_parts_coming, 40)).assertExists()
        TestShots.take("song-volumes-coming")
        compose.onNodeWithText(text(R.string.karaoke_volumes_reset)).assertIsNotEnabled()

        turn(SongPart.VOICE, 0.25f)
        turn(SongPart.GUIDE, 0f)
        assertEquals(TrackVolumes(voice = 0.25f, piano = 1f, guide = 0f), control.now)
        assertEquals("the end of each turn is told", 2, letGo)
        compose.onNodeWithText(text(R.string.karaoke_percent, 25)).assertExists()
        compose.runOnIdle { control = control.copy(state = PartsState.Here) }
        compose.onNodeWithText(text(R.string.karaoke_parts_coming, 40)).assertDoesNotExist()
        TestShots.take("song-volumes-turned")

        compose.onNodeWithText(text(R.string.karaoke_volumes_reset)).assertIsEnabled().performClick()
        assertEquals(TrackVolumes.AS_ON_THE_PAGE, control.now)
        assertEquals("the way back is a turn too", 3, letGo)
    }

    @Test
    fun aSongWithoutASingerHasNoSliderForOne() {
        control = control.copy(parts = setOf(SongPart.PIANO, SongPart.GUIDE), state = PartsState.Here)
        open()
        compose.onNodeWithTag(SONG_VOLUME_TAG + SongPart.VOICE.name).assertDoesNotExist()
        compose.onNodeWithTag(SONG_VOLUME_TAG + SongPart.PIANO.name).assertExists()
    }

    @Test
    fun aSheetThatGoesAwayUnderTheFingerLetsTheSliderGo() {
        open()
        assertEquals(0, letGo)
        compose.runOnIdle { isThere = false }
        compose.waitForIdle()
        assertEquals(1, letGo)
    }

    @Test
    fun partsThatDoNotComeAreToldAndCanBeAskedForAgain() {
        control = control.copy(state = PartsState.Failed(TracksProblem.NO_ROOM))
        open()
        compose.onNodeWithText(text(R.string.karaoke_parts_no_room)).assertExists()
        TestShots.take("song-volumes-no-room")
        compose.onNodeWithText(text(R.string.karaoke_retry)).performClick()
        assertEquals(2, looks)
    }
}
