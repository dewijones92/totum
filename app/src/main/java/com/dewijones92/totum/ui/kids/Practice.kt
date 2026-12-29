package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Cue
import com.dewijones92.totum.kids.Guide
import com.dewijones92.totum.kids.KidsCorner
import kotlinx.coroutines.delay

internal val LocalPractice = compositionLocalOf { Practice() }
internal val LocalClock = staticCompositionLocalOf<FloatState> { mutableFloatStateOf(0f) }

internal class Practice(
    private val known: (Act) -> Int = { Guide.KNOWN },
    private val did: (Act) -> Unit = {},
) {
    private val met = mutableSetOf<Act>()
    private var helped = false
    private var helpers by mutableIntStateOf(0)
    val canShow: Boolean get() = helpers > 0
    var pointsAt by mutableStateOf<String?>(null)
    var asked by mutableIntStateOf(0)
        private set
    var misses by mutableIntStateOf(0)
        private set

    fun times(act: Act?): Int = act?.let(known) ?: 0

    fun showAgain() {
        asked++
    }

    fun helperComes() {
        helpers++
    }

    fun helperGoes() {
        helpers--
    }

    fun missed() {
        misses++
    }

    fun helps() {
        helped = true
    }

    fun touched() {
        helped = false
    }

    fun done(act: Act) {
        if (!helped) did(act)
        helped = false
    }

    fun leaves(act: Act?) {
        act?.let(met::add)
    }

    fun from(act: Act?): Since = Since(times(act) + if (act in met) 1 else 0, asked, misses)

    fun guide(since: Since): Guide = Guide(since.times, misses - since.misses, asked - since.asked)

    internal class Since(val times: Int, var asked: Int, var misses: Int)
}

internal class Help(val soon: Boolean = false, val onlyAsked: Boolean = false, val does: (() -> Unit)? = null)

@Composable
internal fun rememberCue(step: Any, act: Act?, help: Help = Help(), show: suspend () -> Unit): Cue {
    val company = LocalCompany.current
    val practice = LocalPractice.current
    val since = remember(step) { practice.from(act) }
    var cue by remember(step) { mutableStateOf(Cue.NONE) }
    val helps by rememberUpdatedState(help)
    val shows by rememberUpdatedState(show)
    DisposableEffect(practice) {
        practice.helperComes()
        onDispose { practice.helperGoes() }
    }
    DisposableEffect(step) { onDispose { practice.leaves(act) } }
    val waits = practice.asked to help.onlyAsked
    LaunchedEffect(step, waits, practice.misses, company.touches, company.held, company.here) {
        val guide = practice.guide(since)
        if (help.onlyAsked && guide.asked == 0) {
            cue = Cue.NONE
            return@LaunchedEffect
        }
        cue = if (guide.glowsAfterMs == 0L) Cue.GLOW else Cue.NONE
        if (company.held || !company.here) return@LaunchedEffect
        delay(guide.glowsAfterMs)
        cue = Cue.GLOW
        delay(guide.handAfterMs - guide.glowsAfterMs)
        repeat(if (help.soon) 1 else guide.shownTimes) { nth ->
            if (nth > 0) delay(guide.againAfterMs)
            cue = Cue.HAND
            if (help.onlyAsked) since.asked = practice.asked
            shows()
            cue = if (help.onlyAsked) Cue.NONE else Cue.GLOW
            since.asked = practice.asked
            since.misses = practice.misses
        }
        val does = helps.does ?: return@LaunchedEffect
        if (!help.soon) delay(guide.againAfterMs)
        Diag.log(KidsCorner.TAG, if (help.soon) "Mango does it first" else "nobody did it, so it is done for the child")
        practice.helps()
        does()
    }
    return cue
}
