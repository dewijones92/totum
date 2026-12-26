package com.dewijones92.totum.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.quick.KeepOutOfReports
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.ui.common.UnlockIcon
import com.dewijones92.totum.ui.common.UnlockLook
import com.dewijones92.totum.ui.common.bringsUpTheWayOut
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import com.dewijones92.totum.ui.common.rememberUnlockPeek
import com.dewijones92.totum.ui.player.FullscreenEffect
import kotlinx.coroutines.withContext
import kotlin.random.Random

@Composable
fun KidsCornerStage(corner: KidsCorner, kidLock: KidLock) {
    val pinned by kidLock.pinnedBySystem.collectAsStateWithLifecycle()
    val driver by corner.driver.seen.collectAsStateWithLifecycle()
    if (driver.driver.there) KeepOutOfReports()
    BackHandler { Diag.log(KidsCorner.TAG, "back pressed while locked; ignored") }
    FullscreenEffect(active = true, lockLandscape = false)
    DisposableEffect(Unit) {
        corner.inTheGames.open()
        corner.sayHello()
        onDispose {
            corner.inTheGames.close()
            Diag.log(KidsCorner.TAG, "closed")
        }
    }
    LaunchedEffect(Unit) { corner.inTheGames.hushForAlarms() }
    LaunchedEffect(Unit) { corner.driver.open() }
    WithAWayOut(pinned, { why -> kidLock.unlock("$why, in the games (Android has not pinned the app)") }) {
        CompositionLocalProvider(LocalDriver provides driver) {
            KidsGames(remember { corner.rounds() }, corner.inTheGames, pace = rememberPace())
        }
    }
}

/** The padlock over the games stands in the one place they leave free, whichever way the screen is held (ADR 298). */
@Composable
internal fun WithAWayOut(pinned: Boolean, onUnlock: (why: String) -> Unit, games: @Composable () -> Unit) {
    val label = stringResource(R.string.kids_stage)
    val peek = rememberUnlockPeek(KidsCorner.TAG, shows = "the unlock icon", staysMs = WAY_OUT_STAYS_MS)
    val touches = if (pinned) {
        Modifier
    } else {
        Modifier.bringsUpTheWayOut(peek, stringResource(R.string.locked_show_controls))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().testTag(KIDS_STAGE_TAG).semantics { contentDescription = label }.then(touches),
    ) {
        games()
        if (!pinned) {
            val wide = constraints.maxWidth > constraints.maxHeight
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                UnlockIcon(peek, if (wide) UNDER_HOME else TOP_LEFT, onUnlock)
            }
        }
    }
}

@Composable
internal fun KidsGames(
    rounds: Rounds,
    voice: KidsVoice,
    first: Round? = null,
    weather: Weather = remember { Weather.entries.random() },
    firstToPass: Int = remember { Random.nextInt(ANYBODY) },
    pace: Pace = remember { Pace() },
) {
    val visit = remember { Visit(rounds, voice, first) }
    val halt = remember { Halt() }
    val company = rememberCompany()
    val clock = rememberSceneClock(watched = company.here)
    val speed = rememberAnimatorScale()
    val moves = speed > 0f
    val now = visit.round
    val saying = voice.saying.collectAsStateWithLifecycle()
    val written = remember { Written(rounds.settings, saying) }
    val air = Air(
        night = MaterialTheme.colorScheme.background.luminance() < DARK,
        weather = weather,
        firstToPass = firstToPass.takeIf { now == null },
        falls = pace.falls,
    )
    SideEffect { pace.now(showing(now, halt), falling = weather.falls) }
    LaunchedEffect(Unit) { Diag.log(KidsCorner.TAG, "this visit has ${weather.name.lowercase()}, moving=$moves") }
    val land = landOf(now?.let(::placeOf) ?: halt.place, air)
    CompositionLocalProvider(LocalWritten provides written) {
        BoxWithConstraints(Modifier.fillMaxSize().background(land.sky.last()).noticing(company)) {
            val room = roomIn(constraints)
            val look = Look(land, clock, room)
            Landscape(now?.let(::placeOf) ?: halt.place, air, clock, halt)
            halt.travelling?.let { BehindTheTrain(it, room.stage, air) }
            Blooms(land.petals)
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (now == null) {
                    val corner = Modifier.align(if (room.wide) Alignment.TopEnd else Alignment.TopCenter)
                    AnimatedVisibility(halt.travelling == null, corner, fadeIn(), ExitTransition.None) {
                        WhoDrives(room)
                    }
                    Station(visit, air.night, halt, look, voice)
                } else {
                    RoundScreen(now, visit, look, voice) {
                        halt.depart(now, room.friends, moves)
                        visit.over()
                    }
                }
            }
            if (now?.finished == true || halt.travelling != null) Petals()
            halt.travelling?.let {
                BeforeTheTrain(it, room.stage, air)
                AnyTouchSkips(it)
            }
        }
    }
    halt.trip?.let { Rolls(it, speed) }
}

@Composable
private fun Rolls(trip: Trip, speed: Float) = LaunchedEffect(trip, trip.over) {
    Diag.log(KidsCorner.TAG, if (trip.over) "the train is in the meadow" else "the train leaves for the meadow")
    withContext(MovesAt(speed)) { if (trip.over) trip.settle() else trip.go() }
}

private fun showing(round: Round?, halt: Halt): Showing = when {
    round != null -> Showing.GAME
    halt.travelling != null -> Showing.JOURNEY
    else -> Showing.FIRST_SCREEN
}

private data class Sight(val place: Place, val scene: Int)

@Composable
private fun Landscape(place: Place, air: Air, clock: FloatState, halt: Halt) {
    val trip = halt.trip
    Crossfade(Sight(place, halt.scene), label = "the place changes") { sight ->
        val rolls = trip != null && (!trip.over || sight.scene == trip.scene)
        val travel = remember(trip, rolls) {
            if (trip == null || !rolls) Travel.NONE else Travel(far = true) { trip.travelled(sight.scene) }
        }
        Scenery(sight.place, air, clock, travel = travel)
    }
}

const val KIDS_STAGE_TAG = "kids-stage"
internal val KIDS_PAPER = KidsLight.copy(alpha = 0.95f)
internal const val WAY_OUT_STAYS_MS = 10_000L
private const val ANYBODY = 99
private val TOP_LEFT = UnlockLook(
    at = Alignment.TopStart,
    away = PaddingValues(start = 8.dp, top = 8.dp, end = EDGE + CORNER + EDGE),
    iconFirst = true,
    quiet = true,
)
private val UNDER_HOME = UnlockLook(
    at = Alignment.TopEnd,
    away = PaddingValues(start = EDGE, top = EDGE + CORNER, end = EDGE),
    quiet = true,
)
