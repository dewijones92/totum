package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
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
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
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
        compose.assertAllItsWordsShow("exsurge-go")
        compose.assertAllItsWordsShow("exsurge-walk")
        compose.onNodeWithTag("exsurge-go").performScrollTo()
        TestShots.take("takeover-largest-letters")
    }

    @Test
    fun theMorningQuestionShowsBothAnswersWhole() {
        shown { QuestionScreen(DailyAlarm("bins", "Take the bins out"), EIGHT, onAnswer = {}) {} }
        compose.assertAllItsWordsShow("dailyalarm-yes")
        compose.assertAllItsWordsShow("dailyalarm-no")
    }

    @Test
    fun theUnlockNudgeShowsBothAnswersWhole() {
        shown {
            UnlockNudgeScreen(NudgeRequest(60_000, 12, at.toEpochMilli()), at::toEpochMilli, {}, {}, {})
        }
        compose.assertAllItsWordsShow("unlock-nudge-home")
        compose.assertAllItsWordsShow("unlock-nudge-continue")
    }

    @Test
    fun theOneTapAlarmShowsItsButtonWhole() {
        shown {
            QuickAlarmScreen(
                listOf("Tea"),
                { LocalDateTime.of(2026, 12, 24, 10, 0) },
                QuickPresetActions({}, { _, _ -> }, {}),
            ) { _, _ -> }
        }
        compose.assertAllItsWordsShow(QUICK_SET_TAG)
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
        compose.assertAllItsWordsShow(HOLD_DIALOG_NO_TAG)
    }

    private companion object {
        const val LARGEST_LETTERS = 2f
        val EIGHT: LocalDateTime = LocalDateTime.of(2026, 10, 5, 8, 0)
        const val LONG_NO = "No, keep every one of them on this phone"
        val NARROW = 340.dp
    }
}
