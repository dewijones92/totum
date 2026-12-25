package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.ai.DigestRuns
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.digest.TranscriptAnswer
import com.dewijones92.totum.data.digest.TranscriptMoment
import com.dewijones92.totum.data.digest.TranscriptReply
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.player.DIGEST_ASK_TAG
import com.dewijones92.totum.ui.player.LocalDigests
import com.dewijones92.totum.ui.player.TranscriptDigestPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Rule
import org.junit.Test

class AnAnswerFromPartsOfATranscriptSaysSoTest {

    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val found = TranscriptAnswer(
        found = true,
        answer = "They painted the deck pale green.",
        moments = listOf(TranscriptMoment(10_080, "the colour we painted the boat deck in the end")),
    )
    private val playing = PlaybackState(
        itemId = MediaItemId("talk"),
        title = "Yard Talk: three winters on one boat",
        artist = "Someone",
        artworkUrl = null,
        isPlaying = false,
        positionMs = 0,
        durationMs = 11_040_000,
        speed = 1f,
    )

    @After
    fun stop() = scope.cancel()

    private fun words(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun ask(shortened: Boolean) {
        val runs = DigestRuns(
            kept = MutableStateFlow(emptyMap()),
            summarise = { _, _, _ -> AskOutcome.Failed("not asked here") },
            ask = { _, _, _ -> AskOutcome.Answered(TranscriptReply(found, shortened), 1) },
            operations = null,
            scope = scope,
        )
        compose.setContent {
            TotumTheme {
                Surface(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalDigests provides runs) {
                        Column { TranscriptDigestPanel(playing, emptyList(), 0) {} }
                    }
                }
            }
        }
        compose.onNodeWithTag(DIGEST_ASK_TAG).performTextInput("What colour is the deck?")
        compose.onNodeWithText(words(R.string.digest_ask_send)).performClick()
        compose.onNodeWithText(found.answer).assertIsDisplayed()
    }

    @Test
    fun aFoundAnswerFromATranscriptTooLongToSendWholeSaysPartsWereNotRead() {
        ask(shortened = true)

        compose.onNodeWithText(words(R.string.digest_ask_shortened)).assertIsDisplayed()
        TestShots.take("answer-from-parts-of-a-transcript")
    }

    @Test
    fun anAnswerFromATranscriptSentWholeSaysNothingOfTheKind() {
        ask(shortened = false)

        compose.onAllNodesWithText(words(R.string.digest_ask_shortened)).assertCountEquals(0)
    }
}
