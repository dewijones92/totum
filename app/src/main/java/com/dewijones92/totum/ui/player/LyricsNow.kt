package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.flowOf

private val NOWHERE = flowOf(0L)

/** Where the song starts in the file that plays, for a list and for the big words alike. */
@Composable
internal fun LyricsSource?.startsAt(): State<Long> =
    (this?.startsAtMs ?: NOWHERE).collectAsStateWithLifecycle(initialValue = 0L)

/**
 * A song can start before anybody knows how long it is, and without a length Totum has to ask which words fit. When
 * the length arrives while it still asks, [again] is called, once: [askedWith] is a length from then on.
 */
@Composable
internal fun AskAgainWithTheLength(now: LyricsState, askedWith: Long?, lengthMs: Long?, again: () -> Unit) {
    val due = now is LyricsState.Ask && askedWith == null && lengthMs != null
    LaunchedEffect(due) { if (due) again() }
}
