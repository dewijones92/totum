package com.dewijones92.totum.ui.common

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.theme.TotumTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Our longest words on the bar, at the largest letters of Android. Only a name or a reason may add lines to them. */
class FixedWordsTakeFewLinesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Dispatchers.Main)
    private val teller = Teller(scope, toast = {}, readingMs = { STAYS_MS })
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun tearDown() = scope.cancel()

    private fun linesOf(words: String): Int {
        teller.failed(words, "test")
        compose.waitUntil(WAIT_MS) { teller.showing.value?.message?.words == words }
        compose.waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(words).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        teller.putAway(checkNotNull(teller.showing.value))
        compose.waitForIdle()
        return layouts.single().lineCount
    }

    @Test
    fun atTheLargestLettersOurLongestWordsTakeFourLines() {
        compose.setContent {
            TotumTheme {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, LARGEST_LETTERS)) {
                    MessagesHere(teller, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
                }
            }
        }
        compose.waitForIdle()

        val tooLong = LONGEST
            .map { app.getString(it, "", "", "") }
            .associateWith(::linesOf)
            .filterValues { it > MOST_LINES }

        assertEquals(emptyMap<String, Int>(), tooLong)
    }

    private companion object {
        const val STAYS_MS = 60_000L
        const val WAIT_MS = 10_000L
        const val LARGEST_LETTERS = 2f
        const val MOST_LINES = 4

        val LONGEST = listOf(
            R.string.notice_picture_stepped_down,
            R.string.notice_queue_load_timed_out,
            R.string.notice_queue_load_failed,
            R.string.notice_queue_save_failed,
            R.string.notice_nothing_to_explore_film,
            R.string.notice_stays_without_its_picture,
            R.string.watch_without_a_screen,
            R.string.queue_in_order_nothing,
            R.string.share_link_not_opened,
            R.string.drive_backup_first_failed,
            R.string.spoiler_no_home_server,
            R.string.kidtv_failed_none_seen,
            R.string.kidtv_failed_network,
            R.string.kidtv_failed_gone,
            R.string.treat_failed_no_answer,
            R.string.treat_toast_fell_back,
            R.string.refused_live_far,
            R.string.refused_sign_in,
            R.string.pin_home_unsupported,
            R.string.explore_on,
            R.string.gesture_lock_tip,
            R.string.gesture_lock_off,
            R.string.music_favourite_not_confirmed,
            R.string.music_favourite_no_playlist,
            R.string.cast_start_failed,
            R.string.cast_start_failed_again,
            R.string.cast_start_lost,
        )
    }
}
