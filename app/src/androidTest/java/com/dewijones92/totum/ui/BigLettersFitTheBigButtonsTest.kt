package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.dailyalarms.DailyAlarm
import com.dewijones92.totum.dailyalarms.QUICK_SET_TAG
import com.dewijones92.totum.dailyalarms.QuestionScreen
import com.dewijones92.totum.dailyalarms.QuickAlarmScreen
import com.dewijones92.totum.dailyalarms.QuickPresetActions
import com.dewijones92.totum.exsurge.ExsurgeMemory
import com.dewijones92.totum.exsurge.ExsurgeSettings
import com.dewijones92.totum.exsurge.ExsurgeState
import com.dewijones92.totum.exsurge.ExsurgeStats
import com.dewijones92.totum.exsurge.ExsurgeView
import com.dewijones92.totum.exsurge.Summons
import com.dewijones92.totum.exsurge.TakeoverScreen
import com.dewijones92.totum.phoneuse.NudgeRequest
import com.dewijones92.totum.phoneuse.UnlockNudgeScreen
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.HOLD_DIALOG_NO_TAG
import com.dewijones92.totum.ui.common.HoldToConfirmDialog
import com.dewijones92.totum.ui.common.HoldToConfirmTexts
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

class BigLettersFitTheBigButtonsTest {

    @get:Rule
    val compose = createComposeRule()

    private val at = Instant.parse("2026-12-24T10:00:00Z")

    private fun shown(content: @Composable () -> Unit) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, LARGEST_LETTERS)) {
            TotumTheme(darkTheme = false) { Box(Modifier.requiredWidth(NARROW)) { content() } }
        }
    }

    private fun assertAllItsWordsShow(button: String) {
        val words = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and hasAnyAncestor(hasTestTag(button)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("$button has no words", words.isNotEmpty())
        words.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
            val fits = !layout.didOverflowHeight && widest <= layout.size.width + 1
            assertTrue("$button cuts off \"${layout.layoutInput.text}\": widest line $widest in ${layout.size}", fits)
        }
    }

    @Test
    fun theTakeoverShowsALongDestinationWhole() {
        shown {
            TakeoverScreen(
                view = ExsurgeView(
                    settings = ExsurgeSettings(enabled = true),
                    memory = ExsurgeMemory(ExsurgeState.Summoned(Summons(1, at), 1, at, at)),
                    stats = ExsurgeStats.of(emptyList(), at, ZoneOffset.UTC, 0),
                    nextWake = null,
                    stepsAvailable = true,
                    at = at,
                    zone = ZoneOffset.UTC,
                ),
                destination = "Loquax: Mandarin and Cantonese every day",
                onGo = {},
                onJustWalk = {},
                onContinueTotum = {},
                onSnooze = {},
                onSkip = {},
            )
        }
        assertAllItsWordsShow("exsurge-go")
        assertAllItsWordsShow("exsurge-walk")
        compose.onNodeWithTag("exsurge-go").performScrollTo()
        TestShots.take("takeover-largest-letters")
    }

    @Test
    fun theMorningQuestionShowsBothAnswersWhole() {
        shown { QuestionScreen(DailyAlarm("bins", "Take the bins out"), LocalTime.of(7, 30), onAnswer = {}) {} }
        assertAllItsWordsShow("dailyalarm-yes")
        assertAllItsWordsShow("dailyalarm-no")
    }

    @Test
    fun theUnlockNudgeShowsBothAnswersWhole() {
        shown {
            UnlockNudgeScreen(NudgeRequest(60_000, 12, at.toEpochMilli()), at::toEpochMilli, {}, {}, {})
        }
        assertAllItsWordsShow("unlock-nudge-home")
        assertAllItsWordsShow("unlock-nudge-continue")
    }

    @Test
    fun theOneTapAlarmShowsItsButtonWhole() {
        shown {
            QuickAlarmScreen(
                listOf("Tea"),
                LocalDateTime.of(2026, 12, 24, 10, 0),
                QuickPresetActions({}, { _, _ -> }, {}),
            ) { _, _ -> }
        }
        assertAllItsWordsShow(QUICK_SET_TAG)
    }

    @Test
    fun aHoldToConfirmDialogShowsALongNoWhole() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, LARGEST_LETTERS)) {
                TotumTheme(darkTheme = false) {
                    HoldToConfirmDialog(
                        HoldToConfirmTexts(null, "Delete 12 downloads?", "Delete", "Hold to confirm", LONG_NO),
                        onYes = {},
                        onNo = {},
                    )
                }
            }
        }
        assertAllItsWordsShow(HOLD_DIALOG_NO_TAG)
    }

    private companion object {
        const val LARGEST_LETTERS = 2f
        const val LONG_NO = "No, keep every one of them on this phone"
        val NARROW = 340.dp
    }
}
