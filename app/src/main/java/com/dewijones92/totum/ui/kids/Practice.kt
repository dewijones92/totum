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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Cue
import com.dewijones92.totum.kids.Guide
import com.dewijones92.totum.kids.InPlace
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.SilentKidsVoice
import com.dewijones92.totum.kids.isQuiet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal val LocalPractice = compositionLocalOf { Practice() }
internal val LocalVoice = compositionLocalOf<KidsVoice> { SilentKidsVoice() }
internal val LocalClock = staticCompositionLocalOf<FloatState> { mutableFloatStateOf(0f) }

internal class Practice(
    private val known: (Act) -> Int = { Guide.KNOWN },
    private val did: (Act) -> Unit = {},
) {
    private val met = mutableSetOf<Act>()
    private var helped = false
    val here = HereInPlace()
    private var helpers by mutableIntStateOf(0)
    val canShow: Boolean get() = helpers > 0
    private var shows by mutableStateOf(false)
    var pointsAt by mutableStateOf<String?>(null)
    var flying = 0
    var asked by mutableIntStateOf(0)
        private set
    var misses by mutableIntStateOf(0)
        private set

    fun times(act: Act?): Int = act?.let(known) ?: 0

    fun showAgain() {
        here.hand()
        asked++
    }

    fun helperComes() {
        helpers++
    }

    fun helperGoes() {
        helpers--
    }

    suspend fun showing(hand: suspend () -> Unit) {
        shows = true
        try {
            hand()
        } finally {
            shows = false
        }
    }

    suspend fun showed() {
        if (shows) snapshotFlow { shows }.first { !it }
    }

    fun missed() {
        misses++
        here.tell(InPlace.MISS)
    }

    fun helps() {
        helped = true
        here.helped()
    }

    fun touched() {
        helped = false
    }

    fun done(act: Act) {
        if (!helped) {
            here.hand()
            did(act)
        }
        here.ends()
        helped = false
    }

    fun leaves(act: Act?) {
        act?.let(met::add)
    }

    fun from(act: Act?): Since = Since(times(act) + if (act in met) 1 else 0, asked, misses)

    fun guide(since: Since): Guide = Guide(since.times, misses - since.misses, asked - since.asked)

    internal class Since(val times: Int, var asked: Int, var misses: Int)
}

internal class HereInPlace {
    var tells: (InPlace) -> Unit = {}
    var seesNoHands = false
    private var made = false

    fun begins() {
        made = false
    }

    fun ends() {
        made = true
    }

    fun hand() = tell(InPlace.TOUCH)

    fun helped() {
        if (seesNoHands) hand()
        tell(InPlace.HELP)
    }

    fun tell(what: InPlace) {
        if (!made) tells(what)
    }
}

internal class Help(
    val soon: Boolean = false,
    val onlyAsked: Boolean = false,
    val ready: Boolean = true,
    val does: (() -> Unit)? = null,
) {
    fun isDue(guide: Guide): Boolean = ready && (!onlyAsked || guide.asked > 0)
}

@Composable
internal fun rememberCue(step: Any, act: Act?, help: Help = Help(), show: suspend () -> Unit): Cue {
    val company = LocalCompany.current
    val practice = LocalPractice.current
    val voice = LocalVoice.current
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
    LaunchedEffect(step, waits, practice.misses, company.touches, company.held, company.here, help.ready) {
        val guide = practice.guide(since)
        if (!help.isDue(guide)) {
            cue = Cue.NONE
            return@LaunchedEffect
        }
        cue = if (guide.glowsAfterMs == 0L) Cue.GLOW else Cue.NONE
        if (company.held || !company.here) return@LaunchedEffect
        delay(guide.glowsAfterMs)
        cue = Cue.GLOW
        delay(guide.handAfterMs - guide.glowsAfterMs - A_WORD_MAY_FOLLOW_MS)
        repeat(if (help.soon) 1 else guide.shownTimes) { nth ->
            if (nth > 0) delay(guide.againAfterMs)
            company.isBack()
            voice.isQuiet(A_WORD_MAY_FOLLOW_MS)
            cue = Cue.HAND
            if (help.onlyAsked) since.asked = practice.asked
            practice.showing(shows)
            cue = if (help.onlyAsked) Cue.NONE else Cue.GLOW
            since.asked = practice.asked
            since.misses = practice.misses
        }
        val does = helps.does ?: return@LaunchedEffect
        if (!help.soon) delay(guide.againAfterMs)
        company.isBack()
        voice.isQuiet(A_WORD_MAY_FOLLOW_MS)
        Diag.log(KidsCorner.TAG, if (help.soon) "Mango does it first" else "nobody did it, so it is done for the child")
        practice.helps()
        does()
    }
    return cue
}

@Composable
internal fun AsksAgain(ask: (() -> Unit)?) {
    val company = LocalCompany.current
    val practice = LocalPractice.current
    val voice = LocalVoice.current
    val asks by rememberUpdatedState(ask)
    LaunchedEffect(ask == null, company.touches, company.held, company.here) {
        if (ask == null || company.held || !company.here) return@LaunchedEffect
        Guide.ASKS_AFTER_MS.forEachIndexed { nth, silence ->
            voice.isQuiet(silence)
            practice.showed()
            company.isBack()
            voice.isQuiet(A_WORD_MAY_FOLLOW_MS)
            if (!company.stays) return@LaunchedEffect Diag.log(KidsCorner.TAG, "the visit is over; Mango asks no more")
            Diag.log(KidsCorner.TAG, "Mango asks again, ${nth + 1} of ${Guide.ASKS_AFTER_MS.size}")
            asks?.invoke()
        }
    }
}

private const val A_WORD_MAY_FOLLOW_MS = 450L
