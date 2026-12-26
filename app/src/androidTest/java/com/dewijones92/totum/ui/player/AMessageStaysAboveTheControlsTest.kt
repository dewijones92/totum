package com.dewijones92.totum.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.media3.exoplayer.ExoPlayer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.LocalRoomForControls
import com.dewijones92.totum.ui.common.MESSAGE_TAG
import com.dewijones92.totum.ui.common.MessagesHere
import com.dewijones92.totum.ui.common.RoomForControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AMessageStaysAboveTheControlsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Dispatchers.Main)
    private val teller = Teller(scope, toast = {}, readingMs = { STAYS_MS })
    private lateinit var player: ExoPlayer
    private var playing by mutableStateOf(false)

    private val paused = PlaybackState(
        itemId = MediaItemId("film"),
        title = "A film",
        artist = "A channel",
        artworkUrl = null,
        kind = MediaKind.VIDEO,
        isPlaying = false,
        positionMs = 60_000,
        durationMs = 5_400_000,
        speed = 1f,
        hasVideo = true,
    )

    @Before
    fun setUp() = compose.runOnUiThread { player = ExoPlayer.Builder(compose.activity).build() }

    @After
    fun tearDown() {
        compose.runOnUiThread { player.release() }
        scope.cancel()
    }

    private fun bottomOfTheBar() = compose.onNodeWithTag(MESSAGE_TAG).getUnclippedBoundsInRoot().bottom

    @Test
    fun overAFullScreenItLeavesTheSeekBarFreeAndComesDownOnceTheControlsHide() {
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalRoomForControls provides remember { RoomForControls() }) {
                    MessagesHere(teller, Modifier.fillMaxSize()) {
                        VideoStageWithControls(
                            state = paused.copy(isPlaying = playing),
                            player = player,
                            settings = VideoSettings.None,
                            fullscreen = true,
                            onToggleFullscreen = {},
                            onDismiss = {},
                            onTogglePlayPause = {},
                            onSeekTo = {},
                            onSeekBackward = {},
                            onSeekForward = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        teller.failed("❌ Couldn't change the picture: this film has only the one", "test")
        compose.waitUntil(WAIT_MS) { teller.showing.value != null }
        compose.waitForIdle()

        val seekBar = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .getUnclippedBoundsInRoot()
        val withControls = bottomOfTheBar()
        assertTrue("the bar ends at $withControls, the seek bar starts at ${seekBar.top}", withControls <= seekBar.top)
        TestShots.take("message-above-the-controls", withoutToasts = true)

        playing = true
        compose.waitUntil(WAIT_MS) {
            compose.waitForIdle()
            bottomOfTheBar() > withControls
        }
    }

    private companion object {
        const val STAYS_MS = 60_000L
        const val WAIT_MS = 15_000L
    }
}
