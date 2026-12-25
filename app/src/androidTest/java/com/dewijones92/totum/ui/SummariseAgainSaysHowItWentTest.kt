package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.ai.DigestRuns
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.digest.DigestChapter
import com.dewijones92.totum.data.digest.StoredDigest
import com.dewijones92.totum.data.digest.TranscriptDigest
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.player.DIGEST_AGAIN_TAG
import com.dewijones92.totum.ui.player.LocalDigests
import com.dewijones92.totum.ui.player.TranscriptDigestPanel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Rule
import org.junit.Test

class SummariseAgainSaysHowItWentTest {

    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val answer = CompletableDeferred<AskOutcome<TranscriptDigest>>()
    private val kept = StoredDigest(
        TranscriptDigest(
            listOf("Cold rooms help people sleep.", "Screens late in the evening do not."),
            listOf(DigestChapter(0, "Welcome"), DigestChapter(300, "The cold bedroom")),
        ),
        at = 1,
        blocks = 1,
    )
    private val runs = DigestRuns(
        kept = MutableStateFlow(mapOf("talk" to kept)),
        summarise = { _, _, _ -> answer.await() },
        ask = { _, _, _ -> AskOutcome.Failed("not asked here") },
        operations = null,
        scope = scope,
    )
    private val playing = PlaybackState(
        itemId = MediaItemId("talk"),
        title = "A talk about sleep",
        artist = "Someone",
        artworkUrl = null,
        isPlaying = false,
        positionMs = 0,
        durationMs = 1_200_000,
        speed = 1f,
    )

    @After
    fun stop() = scope.cancel()

    private fun words(id: Int, vararg with: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *with)

    @Test
    fun itSaysItIsWorkingAndThenWhyItFailedEvenWhenThePageWasLeftMeanwhile() {
        var open by mutableStateOf(true)
        compose.setContent {
            TotumTheme {
                Surface(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalDigests provides runs) {
                        Column { if (open) TranscriptDigestPanel(playing, emptyList(), 0) {} }
                    }
                }
            }
        }

        compose.onNodeWithTag(DIGEST_AGAIN_TAG).performClick()
        compose.onNodeWithTag(DIGEST_AGAIN_TAG).assertIsNotEnabled()
        compose.onNodeWithText(words(R.string.digest_working)).assertIsDisplayed()
        TestShots.take("summarise-again-working")

        open = false
        compose.waitForIdle()
        answer.complete(AskOutcome.Failed("❌ The home server is busy"))
        compose.waitForIdle()
        open = true

        compose.onNodeWithText(words(R.string.digest_failed, "The home server is busy")).assertIsDisplayed()
        compose.onNodeWithTag(DIGEST_AGAIN_TAG).assertIsEnabled()
        TestShots.take("summarise-again-failed")
    }
}
